package lab;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static lab.Config.require;
import static com.friney.settlement.Settlement.Method;

public final class Main {
    static final AtomicBoolean stop=new AtomicBoolean();
    public static void main(String[] args){
        if(System.console()==null) System.setOut(new java.io.PrintStream(System.out,true,java.nio.charset.StandardCharsets.UTF_8));
        Runtime.getRuntime().addShutdownHook(new Thread(()->stop.set(true)));
        try{int code=cli(args);if(code!=0)System.exit(code);}
        catch(IllegalArgumentException|com.google.gson.JsonParseException e){System.err.println(e.getMessage());System.exit(2);}
        catch(Exception e){e.printStackTrace();System.exit(1);}
    }
    static int cli(String... args)throws Exception{
        String command=args.length==0?"--help":args[0];
        if(command.equals("--help")){
            System.out.println("""
                FairSplit Experiments   Java 21
                gui
                generate --config FILE --out DIR
                compare --input FILE_OR_DIR --algorithms all|GREEDY,EXACT,GA,SA,BNB,DP,HYBRID --out DIR [--config FILE]
                run и compare: [--budget-ms 100] [--calibrate]
                run --config FILE --out DIR [--headless] [--confirm-large] [--pilot DIR]
                analyze --input DIR --out DIR [--reference DIR]
                exact-study --input DIR --out DIR [--resume]
                resume --input DIR
                --config принимает встроенный сценарий (builtin:demo, builtin:pilot) или путь к JSON.
                """);return 0;
        }
        if(command.equals("gui")){DesktopApp.open();return 0;}
        System.setProperty("java.awt.headless","true");
        Map<String,String> flags=new HashMap<>();
        for(int i=1;i<args.length;i++){
            String key=args[i];
            require(!key.equals("--forecast"),"Параметр --forecast удалён. Hybrid использует только P95.");
            if(Set.of("--headless","--confirm-large","--resume","--calibrate").contains(key))flags.put(key,"yes");
            else{
                require(Set.of("--input","--out","--config","--algorithms","--reference","--pilot","--budget-ms").contains(key) && i+1<args.length,"Проверьте аргумент "+key);
                flags.put(key,args[++i]);
            }
        }
        Path input=flags.containsKey("--input")?Path.of(flags.get("--input")):null;
        boolean resume=command.equals("resume");
        Path out=resume?input:flags.containsKey("--out")?Path.of(flags.get("--out")):null;
        require(out!=null,"Укажите каталог результатов");
        if(command.equals("exact-study")){
            require(input!=null,"Нужен каталог exact-20-extended");
            return Study.run(input,out,flags.containsKey("--resume"),stop::get);
        }
        if(command.equals("analyze")){
            require(input!=null,"Нужен --input");
            Report report=new Report(input,out);
            if(flags.containsKey("--reference"))report.reference(Path.of(flags.get("--reference")));
            report.generate();return 0;
        }
        require(Set.of("generate","compare","run","resume").contains(command),"Неизвестная команда");
        require(resume || command.equals("compare") || flags.containsKey("--config"),"Нужен --config");
        Config c=resume?Runner.config(out):flags.containsKey("--config")?Store.config(flags.get("--config")):new Config();
        if(command.equals("generate")){
            require(c.sizes.length==1 && c.mode.equals("base") && c.graphs==1,"generate создаёт один набор");
            var d=Runner.generate(c);Store.save(out.resolve("dataset.json"),d);
            System.out.println(d.datasetId()+" "+d.checksum()+" seed="+d.seed());return 0;
        }
        Data data=null;
        if(command.equals("compare")){
            require(input!=null,"Нужен --input");data=Runner.load(input);
            c.sizes=new int[]{data.ids().size()};c.graphs=1;
        }
        if(flags.containsKey("--algorithms")){
            require(!resume,"Для resume настройки неизменны");
            String a=flags.get("--algorithms");
            c.methods=a.equalsIgnoreCase("all")?Method.values():Arrays.stream(a.toUpperCase(Locale.ROOT).split(",")).map(Method::valueOf).toArray(Method[]::new);
            if(c.implicitBudget && Arrays.asList(c.methods).contains(Method.HYBRID))c.budgetMs=100;
        }
        require(!resume||Collections.disjoint(flags.keySet(),Set.of("--budget-ms","--calibrate")),"Для resume настройки неизменны");
        if(flags.containsKey("--budget-ms"))c.budgetMs=Long.parseLong(flags.get("--budget-ms"));
        if(flags.containsKey("--calibrate"))c.hybridCalibration=true;
        Runner runner=new Runner(out,c,stop::get,System.out::println);
        System.out.println(Store.json.toJson(c));
        System.out.println("Задач: "+runner.plan.total+" · "+runner.plan.estimate(Path.of(flags.getOrDefault("--pilot","debt-experiments/runs/pilot"))));
        require(resume || runner.plan.total<10000 || flags.containsKey("--confirm-large"),runner.plan.total+" задач. Для большой серии нужен --confirm-large");
        if(!runner.execute(resume,data))return 130;
        new Report(out,out).generate();
        System.out.println("Готово: "+out.resolve("report.md"));return 0;
    }
}
