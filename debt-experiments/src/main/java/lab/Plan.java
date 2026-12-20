package lab;

import java.util.*;
import java.util.stream.*;
import static com.friney.settlement.Settlement.Method;
import static lab.Config.require;

final class Plan {
    record Variant(String factor,String level,Config c){}
    record Job(int index,int size,Method method,long seed,int repeat,Variant variant){}
    final Config config;
    final List<List<Variant>> bySize=new ArrayList<>();
    final long total;
    Plan(Config c){
        config=c;c.check();
        long count=0;
        for(int n:c.sizes){
            require(n>=0 && n<=10000,"Размер вне 0…10000");
            List<Variant> variants=new ArrayList<>();
            switch(c.mode){
                case "one","settings" -> {
                    for(var entry:c.factors.entrySet()){
                        String key=entry.getKey();
                        if(c.mode.equals("settings")){
                            Method method=key.equals("generations")?Method.GA:key.equals("budgetMs")?Method.EXACT:Method.SA;
                            Config base=c.copy();base.methods=new Method[]{method};
                            variants.add(new Variant(key,"base",base));
                            for(double v:entry.getValue()){
                                Config a=base.copy();
                                apply(a,n,key,v);
                                if(!Store.json.toJson(a).equals(Store.json.toJson(base)))variants.add(new Variant(key,String.valueOf(v),a));
                            }
                        }else for(double v:entry.getValue()){
                            Config a=c.copy();apply(a,n,key,v);
                            variants.add(new Variant(key,String.valueOf(v),a));
                        }
                    }
                }
                case "grid","random" -> {
                    List<Map<String,Double>> grid=new ArrayList<>();grid.add(new LinkedHashMap<>());
                    for(var e:c.factors.entrySet()){
                        require((long)grid.size()*e.getValue().length<=10000,"Слишком большая сетка факторов");
                        var next=new ArrayList<Map<String,Double>>();
                        for(var row:grid)for(double v:e.getValue()){
                            var a=new LinkedHashMap<>(row);a.put(e.getKey(),v);next.add(a);
                        }
                        grid=next;
                    }
                    if(c.mode.equals("random")){
                        require(c.samples>0 && c.samples<=grid.size(),"Укажите samples в пределах сетки");
                        Collections.shuffle(grid,new Random(c.seed));grid=grid.subList(0,c.samples);
                    }
                    for(var row:grid){
                        Config a=c.copy();
                        for(String key:List.of("active","debtors"))if(row.containsKey(key))apply(a,n,key,row.get(key));
                        row.forEach((key,v)->{if(!key.equals("active") && !key.equals("debtors"))apply(a,n,key,v);});
                        variants.add(new Variant(String.join("+",row.keySet()),row.values().toString(),a));
                    }
                }
                default -> variants.add(new Variant("n",String.valueOf(n),c.copy()));
            }
            for(var v:variants){
                v.c.check();
                new Generator(v.c,n,c.seed).make("preflight",c.seed);
                count=Math.addExact(count,Math.multiplyExact((long)c.graphs*c.repeats,v.c.methods.length));
            }
            bySize.add(variants);
        }
        total=count;
    }
    String estimate(java.nio.file.Path pilot)throws java.io.IOException{
        var file=pilot.resolve("points.json");
        if(!java.nio.file.Files.exists(file))return "Нет пилота для предварительной оценки";
        Config old=Runner.config(pilot);
        var manifest=Store.read(pilot.resolve("manifest.json"),Map.class);
        if(!manifest.get("os").toString().startsWith(System.getProperty("os.name")))return "Другая ОС пилота";
        var points=Store.read(file,Report.Point[].class);
        double millis=0;long covered=0;
        for(int i=0;i<bySize.size();i++)for(var v:bySize.get(i))for(var method:v.c.methods){
            for(var p:points)if(p.key().method().equals(method.name()) && p.key().n()==config.sizes[i]){
                long runs=(long)config.graphs*config.repeats;
                millis+=runs*((p.time()==null?0:p.time()*(1-p.timeout()))+p.timeout()*old.budgetMs);
                covered+=runs;break;
            }
        }
        return "По пилоту ≈ "+Math.round(millis/1000)+" с для "+covered+" из "+total+" задач без записи и прогрева при настройках пилота";
    }
    static int integer(double v){require(v>=0 && v<=Integer.MAX_VALUE && v==(int)v,"Нужно целое неотрицательное значение");return (int)v;}
    static void apply(Config a,int n,String key,double v){
        boolean setting=Set.of("temperature","cooling","interval","steps","generations","budgetMs").contains(key);
        require(setting==a.mode.equals("settings"),"Режим не соответствует "+key);
        if(!setting && !key.equals("cycles") && !key.equals("density"))
            require(a.preset.equals("balances"),"Для "+key+" нужен balances");
        switch(key){
            case "temperature" -> a.temperature=v;
            case "cooling" -> a.cooling=v;
            case "interval" -> a.interval=integer(v);
            case "steps" -> a.steps=integer(v);
            case "generations" -> a.generations=integer(v);
            case "budgetMs" -> a.budgetMs=integer(v);
            case "density" -> {require(v>=0 && v<=1,"Плотность 0…1");a.density=v;}
            case "cycles" -> a.cycles=integer(v);
            case "active" -> {require(v>=0 && v<=1,"Доля 0…1");a.zeros=n-(int)Math.round(n*v);}
            case "debtors" -> {require(v>0 && v<1,"Доля должников (0,1)");a.D=(int)Math.round((n-a.zeros)*v);a.C=n-a.zeros-a.D;}
            case "pairs" -> {require(v>=0 && v<=1,"Доля пар 0…1");a.pairs=(int)Math.round(v*(n-a.zeros)/2);}
            case "spread" -> a.max=integer(v);
            case "repeat" -> a.repeat=v;
            default -> throw new IllegalArgumentException("Нет такого фактора "+key);
        }
    }
    long seed(int index){return new SplittableRandom(config.seed+index).nextLong();}
    String family(int index){return Store.hash(config.seed+"/"+index).substring(0,20);}
    List<Variant> variants(int index){return bySize.get(index/config.graphs);}
    int size(int index){return config.sizes[index/config.graphs];}
    int families(){return Math.multiplyExact(config.graphs,config.sizes.length);}
    List<Job> jobs(int index){
        List<Job> jobs=new ArrayList<>();
        for(var v:variants(index))for(int rep=0;rep<config.repeats;rep++){
            long seed=rep==0?config.algorithmSeed:new SplittableRandom(config.algorithmSeed+rep).nextLong();
            var order=new ArrayList<>(List.of(v.c.methods));
            Collections.shuffle(order,new Random(seed^seed(index)));
            for(var m:order)jobs.add(new Job(index,size(index),m,seed,rep,v));
        }
        return jobs;
    }
}
