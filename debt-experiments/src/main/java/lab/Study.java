package lab;

import com.friney.debtoptimizer.*;
import com.friney.settlement.Settlement.Method;
import java.io.*;
import java.math.BigDecimal;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.function.BooleanSupplier;
import static lab.Store.*;
import static lab.Config.require;
import static com.friney.settlement.Settlement.Method.*;

/** Парный протокол на фиксированном наборе из приложения к эксперименту. */
final class Study {
    static final int[] LIMITS={250,1000,5000,10000,30000,60000};
    static final long SEED=20261220;
    static final String IDS_HASH="55ad457ace8b27260985d82663d9d7f70b57cb15996af40c0da5efab09ca5f10";
    record Key(String id, Method method,int ms){
        String file(){return ms+"/"+method+"/"+id+".json";}
    }
    record Measurement(int ordinal,Key key,String familyId,String started,Adapter.Trial result){}
    static Config config(int ms){
        Config c=new Config();c.sizes=new int[]{20};c.graphs=30;c.methods=new Method[]{BNB,DP};
        c.budgetMs=ms;c.memoryMB=256;c.workers=1;c.seed=c.algorithmSeed=SEED;c.warmup=1;c.check();
        return c;
    }
    static List<Data> inputs(Path src)throws IOException{
        var ids=Files.readAllLines(src.resolve("ids.txt"));
        require(ids.size()==30 && Set.copyOf(ids).size()==30 &&
            hash(String.join("\n",ids)+"\n").equals(IDS_HASH),"Неверный контрольный список");
        var rows=Files.readAllLines(src.resolve("input-map.csv"));
        require(rows.size()==31,"Нужны 30 входов");
        var seen=new HashSet<String>();var inputs=new ArrayList<Data>();
        for(String id:ids){
            String[] f=Views.parse(rows.stream().filter(s->s.startsWith(id+",")).findFirst().orElseThrow());
            Data d=Runner.load(src.resolve("inputs/"+id+".json"));
            require(id.equals(d.datasetId()) && d.ids().size()==20 && f[2].equals("20") && f[1].equals(d.familyId())
                && d.seed()==Long.parseLong(f[4]) && Long.parseLong(f[3])==SEED && Long.parseLong(f[5])==SEED
                && seen.add(d.checksum()) && f[7].equals(Data.sum(d.ids(),d.debts())),id);
            inputs.add(d);
        }
        return inputs;
    }
    static List<Key> schedule(List<Data> inputs){
        List<Key> jobs=new ArrayList<>();
        int first=new Random(SEED).nextInt(2);
        for(int ms:LIMITS){
            for(int i=0;i<inputs.size();i++){
                boolean bnbFirst=(i+first)%2==0;
                for(Method m:bnbFirst?List.of(BNB,DP):List.of(DP,BNB))
                    jobs.add(new Key(inputs.get(i).datasetId(),m,ms));
            }
            first^=1;
        }
        return jobs;
    }
    static void validate(Data d,Key key,Adapter.Trial t){
        require(d.datasetId().equals(key.id) && t.checksum().equals(d.checksum()) && key.method==t.method()
            && key.ms==t.budgetMs() && t.seed()==SEED,"Контрольная сумма или параметры "+key);
        if(t.valid()){
            var people=d.ids().stream().map(Participant::new).toList();
            var debts=d.debts().stream().map(e->new OriginalDebt(d.ids().get(e.from()),d.ids().get(e.to()),BigDecimal.valueOf(e.cents(),2))).toList();
            var plan=t.plan().stream().map(p->new Transfer(p.from(),p.to(),p.amount())).toList();
            require(DebtValidator.validate(people,debts,plan).isValid(),"Недопустимый план "+key);
        }
    }
    static void checked(Measurement a,Data d,int i,Key key){
        require(a.key.equals(key) && a.ordinal==i && a.familyId.equals(d.familyId())
            && a.result.params().equals(config(key.ms).options(key.method).toString()),"Чужая запись "+i);
        validate(d,key,a.result);
    }
    static int run(Path src,Path dir,boolean resume,BooleanSupplier cancel)throws IOException{
        var inputs=inputs(src);
        var jobs=schedule(inputs);
        require(jobs.size()==360 && Set.copyOf(jobs).size()==360,"План");
        var env=environment(config(250));
        env.put("inputMap",hash(Files.readString(src.resolve("input-map.csv"))));
        env.put("schedule",hash(json.toJson(jobs)));env.put("tasks",jobs.size());
        env.put("limitsMs",LIMITS);env.put("warmup","BNB, DP / demo / once per JVM");
        env.put("protocol",hash(env.get("signature")+"/"+env.get("inputMap")+"/"+env.get("schedule")));
        if(!resume)Files.createDirectory(dir);
        try(var channel=FileChannel.open(dir.resolve(".lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE);
                var lock=channel.tryLock()){
            require(lock!=null,"Папка занята");
            Path manifest=dir.resolve("manifest.json");
            if(resume){
                require(read(manifest,Map.class).get("protocol").equals(env.get("protocol")),"Изменилась сборка, среда или входы");
                require(inputs(dir).stream().map(Data::checksum).toList().equals(inputs.stream().map(Data::checksum).toList()),"Подмена входа");
                for(int ms:LIMITS)require(json.toJson(config(ms)).equals(Files.readString(dir.resolve(ms+"/config.json"))),"Конфигурация");
            }else{
                Files.createDirectories(dir.resolve("inputs"));
                for(String f:List.of("ids.txt","input-map.csv"))Files.copy(src.resolve(f),dir.resolve(f));
                for(var d:inputs){
                    Path p=Path.of("inputs",d.datasetId()+".json");
                    Files.copy(src.resolve(p),dir.resolve(p));
                }
                for(int ms:LIMITS)save(dir.resolve(ms+"/config.json"),config(ms));
                save(manifest,pretty.toJson(env));
            }
            boolean warm=false;int done=0;
            for(var key:jobs){
                if(cancel.getAsBoolean())return 130;
                var d=inputs.get((done/2)%30);
                Path file=dir.resolve("raw/"+key.file());
                if(Files.exists(file)){
                    checked(read(file,Measurement.class),d,done++,key);continue;
                }
                if(!warm){
                    var demo=Runner.generate(Config.preset("demo"));
                    for(var m:List.of(BNB,DP)){
                        var result=Adapter.run(demo,Features.of(demo,0),config(250),m,SEED,cancel);
                        if(cancel.getAsBoolean())return 130;
                        require(result.proven() && result.count()==3,"Прогрев "+m);
                    }
                    warm=true;
                }
                var cfg=config(key.ms);var f=Features.of(d,0);
                String at=Instant.now().toString();
                var t=Adapter.run(d,f,cfg,key.method,SEED,cancel);
                var record=new Measurement(done,key,d.familyId(),at,t);
                if(t.stop().equals("CANCELLED")){save(dir.resolve("cancelled/"+key.file()),record);return 130;}
                save(file,record);
                checked(record,d,done++,key);
                save(dir.resolve("checkpoint.json"),Map.of("completed",done,"last",key));
                if(done%60==0)System.out.println(done+"/360 · "+key.ms+" ms");
            }
        }
        return 0;
    }
}
