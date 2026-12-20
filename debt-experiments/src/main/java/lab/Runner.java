package lab;

import java.util.*;
import java.nio.file.*;
import java.io.*;
import java.util.function.*;
import static lab.Config.require;
import static com.friney.settlement.Settlement.*;

final class Runner {
    final Path dir;
    final Plan plan;
    final Config c;
    final BooleanSupplier cancel;
    final Consumer<String> progress;
    record Input(Data data,Features features){}
    record Entry(int number,Plan.Job job,Input input,Adapter.Trial result){}
    interface Sink {void accept(List<Entry> family)throws IOException;}
    Runner(Path dir,Config c,BooleanSupplier cancel,Consumer<String> progress){
        this.dir=dir;this.c=c;plan=new Plan(c);this.cancel=cancel;this.progress=progress;
    }
    static Config config(Path dir)throws IOException{return Store.read(dir.resolve("config.json"),Config.class);}
    static Data load(Path path)throws IOException{
        var root=com.google.gson.JsonParser.parseString(Files.readString(Files.isDirectory(path)?path.resolve("dataset.json"):path)).getAsJsonObject();
        return Store.json.fromJson(root.has("data")?root.get("data"):root,Data.class);
    }
    static Data generate(Config c){
        c.check();
        return new Generator(c,c.sizes[0],c.seed).make(Store.hash(c.seed+"/0").substring(0,20),c.seed);
    }
    static Path trial(Path dir,int i,int j){return dir.resolve("raw/"+i+"/"+j+".json");}
    static String slot(Plan.Job j){return Store.hash(j.variant().factor()+":"+j.variant().level()).substring(0,16);}
    Input input(Plan.Job j,Data imported,boolean create)throws IOException{
        int i=j.index();
        Path file=dir.resolve("inputs/"+i+"/"+(c.mode.equals("settings")?"shared":slot(j))+".json");
        if(Files.exists(file))return Store.read(file,Input.class);
        require(create,"Нет набора "+file);
        Data data=imported!=null?imported:new Generator(j.variant().c(),j.size(),plan.seed(i)).make(plan.family(i),plan.seed(i));
        Input in=new Input(data,Features.of(data,c.triplesLimit));
        Store.save(file,in);
        if(i==0 && !Files.exists(dir.resolve("dataset.json")))Store.save(dir.resolve("dataset.json"),data);
        return in;
    }
    boolean execute(boolean resume,Data imported)throws IOException{
        progress.accept("Задач: "+plan.total+" · прогревов: "+c.warmup);
        Path file=dir.resolve("manifest.json");
        if(resume)require(Files.exists(file),"Серия не найдена");
        else require(!Files.exists(file) && !Files.exists(dir.resolve("raw")) && !Files.exists(dir.resolve("inputs")),"Папка занята. Используйте resume или другую папку");
        if(imported!=null)require(plan.families()==1 && c.mode.equals("base") && imported.ids().size()==plan.size(0),"Для импорта нужен один набор соответствующего размера");
        Files.createDirectories(dir);
        try(var channel=java.nio.channels.FileChannel.open(dir.resolve(".lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE);
            var lock=channel.tryLock()){
            require(lock!=null,"Серия уже выполняется");
            var env=Store.environment(c);
            if(resume){
                var prior=Store.read(file,Map.class);
                require(env.get("signature").equals(prior.get("signature")),"Изменена конфигурация, исходники или среда");
                if(Boolean.TRUE.equals(prior.get("imported"))){
                    imported=load(dir);require(imported.checksum().equals(prior.get("inputHash")),"Подменён импорт");
                }
            }else{
                env.put("imported",imported!=null);
                if(imported!=null){Store.save(dir.resolve("dataset.json"),imported);env.put("inputHash",imported.checksum());}
                env.put("tasks",plan.total);env.put("availability",catalog());
                Store.save(dir.resolve("config.json"),c);Store.save(file,Store.pretty.toJson(env));
            }
            var demo=generate(Config.preset("demo"));
            var features=Features.of(demo,0);
            var selected=EnumSet.noneOf(Method.class);
            for(var variants:plan.bySize)for(var v:variants)Collections.addAll(selected,v.c().methods);
            for(int w=0;w<c.warmup;w++)for(Method m:selected)if(!cancel.getAsBoolean())
                Adapter.run(demo,features,c,m,w,cancel);
            long done=0,computed=0;long start=System.nanoTime();
            for(int i=0;i<plan.families();i++){
                long[] baseline=null;
                var inputs=new HashMap<String,Input>();
                int j=0;
                for(var job:plan.jobs(i)){
                    if(cancel.getAsBoolean())return false;
                    String key=c.mode.equals("settings")?"shared":slot(job);
                    Input in=inputs.get(key);
                    if(in==null){
                        in=input(job,imported,true);inputs.put(key,in);
                        if(c.mode.equals("one") && List.of("cycles","density").contains(job.variant().factor()) &&
                                !c.preset.equals("graph")){
                            if(baseline==null)baseline=in.data.balances();
                            require(Arrays.equals(baseline,in.data.balances()),"Не совпали парные балансы");
                        }
                    }
                    Path path=trial(dir,i,j++);
                    if(Files.exists(path)){
                        var prior=Store.read(path,Adapter.Trial.class);
                        require(prior.seed()==job.seed() && prior.method()==job.method() && prior.checksum().equals(in.data.checksum()),"Не совпала контрольная точка");
                    }else{
                        var t=Adapter.run(in.data,in.features,job.variant().c(),job.method(),job.seed(),cancel);
                        if(t.stop().equals("CANCELLED")){
                            Store.save(path.resolveSibling("cancelled-"+j+".json"),t);return false;
                        }
                        Store.save(path,t);computed++;
                        if(plan.total<=16 || !t.valid() && !t.timeout() && !t.skipped())
                            progress.accept(t.method()+" "+t.state()+" · "+t.count()+" · "+t.ms()+" мс · "+t.params()+" seed="+t.seed()+" "+t.detail());
                    }
                    done++;
                    if(done%Math.max(1,plan.total/100)==0 || done==plan.total){
                        double seconds=(System.nanoTime()-start)/1e9;
                        progress.accept(done+"/"+plan.total+" · "+(long)seconds+" с · осталось ≈ "+
                                (computed==0?"?":(long)(seconds*(plan.total-done)/computed))+" с");
                    }
                }
                Store.save(dir.resolve("checkpoint.json"),Map.of("done",done,"total",plan.total));
            }
            return true;
        }
    }
    void scan(Sink sink)throws IOException{
        for(int i=0;i<plan.families();i++){
            var entries=new ArrayList<Entry>();
            var inputs=new HashMap<String,Input>();
            int j=0;
            for(var job:plan.jobs(i)){
                Path path=trial(dir,i,j++);
                String key=c.mode.equals("settings")?"shared":slot(job);
                if(!inputs.containsKey(key))inputs.put(key,input(job,null,false));
                var in=inputs.get(key);
                var t=Store.read(path,Adapter.Trial.class);
                require(t.checksum().equals(in.data.checksum()) && t.method()==job.method() && t.seed()==job.seed(),"Несовпадение запуска "+path);
                entries.add(new Entry(j-1,job,in,t));
            }
            sink.accept(entries);
        }
    }
}
