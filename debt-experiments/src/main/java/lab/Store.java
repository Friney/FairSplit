package lab;

import com.google.gson.*;
import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.lang.management.ManagementFactory;
import java.time.Instant;
import java.util.stream.Stream;

final class Store {
    static final Gson json=new GsonBuilder().disableHtmlEscaping().setStrictness(Strictness.STRICT).create();
    static final Gson pretty=new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    static <T>T parse(String s,Class<T> type){
        if(type==Config.class){
            var fields=JsonParser.parseString(s).getAsJsonObject();
            if(fields.has("hybridForecast")){
                var old=fields.remove("hybridForecast");
                Config.require(old.isJsonPrimitive() && "P95".equals(old.getAsString()),
                        "Режим hybridForecast="+old+" больше не поддерживается. Доступен только P95.");
            }
            for(var k:fields.keySet()){
                try{var f=type.getDeclaredField(k);Config.require(!java.lang.reflect.Modifier.isStatic(f.getModifiers())&&!java.lang.reflect.Modifier.isTransient(f.getModifiers()),k);}
                catch(Exception e){throw new IllegalArgumentException("Неизвестное поле "+k);}
            }
            var c=json.fromJson(fields,Config.class);
            c.implicitBudget=!fields.has("budgetMs");
            if(c.implicitBudget && Arrays.asList(c.methods).contains(com.friney.settlement.Settlement.Method.HYBRID))c.budgetMs=100;
            return type.cast(c);
        }
        return Objects.requireNonNull(json.fromJson(s,type));
    }
    // Для анализа старого запуска параметры поиска уже не исполняются.
    static Config reportConfig(Path dir)throws IOException{
        var fields=JsonParser.parseString(Files.readString(dir.resolve("config.json"))).getAsJsonObject();
        var manifest=read(dir.resolve("manifest.json"),Map.class);
        Config.require(hash(json.toJson(fields)).equals(manifest.get("configHash")),"Конфигурация изменена");
        fields.remove("hybridForecast");
        return parse(fields.toString(),Config.class);
    }
    static <T>T read(Path p,Class<T> type)throws IOException{return parse(Files.readString(p),type);}
    static BufferedReader resource(String name)throws IOException{
        var stream=Store.class.getResourceAsStream("/"+name);
        if(stream==null)throw new FileNotFoundException("В сборке нет ресурса "+name);
        return new BufferedReader(new InputStreamReader(stream,StandardCharsets.UTF_8));
    }
    static Config builtin(String id)throws IOException{
        Config.require(id.matches("[a-z0-9-]+"),"Недопустимое имя конфигурации "+id);
        try(var reader=resource("configs/"+id+".json")){
            return parse(reader.lines().collect(java.util.stream.Collectors.joining("\n")),Config.class);
        }
    }
    static Config config(String argument)throws IOException{
        if(argument.startsWith("builtin:"))return builtin(argument.substring("builtin:".length()));
        Path file=Path.of(argument);
        // Совместимость с командами до переноса встроенных сценариев в JAR.
        String oldPath=argument.replace('\\','/');
        if(oldPath.matches("debt-experiments/configs/[a-z0-9-]+\\.json") && Files.notExists(file))
            return builtin(oldPath.substring(oldPath.lastIndexOf('/')+1,oldPath.length()-5));
        return read(file,Config.class);
    }
    static void save(Path p,Object value)throws IOException{
        Files.createDirectories(p.toAbsolutePath().getParent());
        Path tmp=p.resolveSibling(p.getFileName()+".tmp");
        Files.writeString(tmp,value instanceof String s?s:json.toJson(value));
        Files.move(tmp,p,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
    }
    static MessageDigest digest(){
        try{return MessageDigest.getInstance("SHA-256");}catch(Exception e){throw new AssertionError(e);}
    }
    static String hash(String s){return HexFormat.of().formatHex(digest().digest(s.getBytes(StandardCharsets.UTF_8)));}
    static String sources(String module)throws IOException{
        Path dir=Path.of(module);
        var md=digest();
        try(var paths=Files.walk(dir.resolve("src"))){
            for(Path p:Stream.concat(paths.filter(Files::isRegularFile),Stream.of(dir.resolve("settings.gradle"),dir.resolve("build.gradle")))
                    .filter(Files::isRegularFile).sorted().toList()){
                md.update(dir.relativize(p).toString().replace('\\','/').getBytes(StandardCharsets.UTF_8));
                md.update(Files.readAllBytes(p));
            }
        }
        return HexFormat.of().formatHex(md.digest());
    }
    static String git(String... args){
        try{
            var cmd=new ArrayList<String>();
            if(System.getProperty("os.name").startsWith("Windows"))cmd.addAll(List.of("wsl.exe","--exec"));
            cmd.add("git");Collections.addAll(cmd,args);
            var p=new ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            String s=new String(p.getInputStream().readAllBytes(),StandardCharsets.UTF_8);
            if(p.waitFor()==0)return s.trim();
        }catch(Exception ignored){}
        return null;
    }
    static Map<String,Object> environment(Config c)throws IOException{
        var m=new LinkedHashMap<String,Object>();
        m.put("configHash",hash(json.toJson(c)));
        for(String name:List.of("debt-optimizer","debt-experiments"))m.put(name,sources(name));
        m.put("os",System.getProperty("os.name")+" "+System.getProperty("os.version")+" "+System.getProperty("os.arch"));
        String cpu=System.getenv("PROCESSOR_IDENTIFIER");
        if(cpu==null && Files.exists(Path.of("/proc/cpuinfo")))try(var lines=Files.lines(Path.of("/proc/cpuinfo"))){
            cpu=lines.filter(l->l.startsWith("model name")).findFirst().orElse(null);
        }
        m.put("cpu",Objects.toString(cpu,"unknown"));
        m.put("threads",Runtime.getRuntime().availableProcessors());
        m.put("heap",Runtime.getRuntime().maxMemory());
        m.put("physicalMemory",((com.sun.management.OperatingSystemMXBean)ManagementFactory.getOperatingSystemMXBean()).getTotalMemorySize());
        m.put("java",System.getProperty("java.vm.name")+" "+Runtime.version());
        m.put("jvm",ManagementFactory.getRuntimeMXBean().getInputArguments().stream().filter(a->a.matches("-X(mx|ms).*|-XX:.*|-Djava.awt.headless=.*")).toList());
        m.put("library","0.1.0-SNAPSHOT");m.put("solver","CP-SAT 9.9.3963");m.put("workers",c.workers);
        for(Class<?> cl:List.of(Main.class,com.friney.settlement.Settlement.class)){
            try{
                Path jar=Path.of(cl.getProtectionDomain().getCodeSource().getLocation().toURI());
                if(Files.isRegularFile(jar))m.put(cl.getSimpleName()+"Jar",HexFormat.of().formatHex(digest().digest(Files.readAllBytes(jar))));
            }catch(java.net.URISyntaxException ex){throw new IOException(ex);}
        }
        m.put("signature",hash(json.toJson(m)));
        m.put("head",Objects.toString(git("rev-parse","HEAD"),"unknown"));
        var status=git("status","--porcelain");m.put("dirty",status==null?"unknown":!status.isEmpty());
        m.put("start",Instant.now().toString());
        return m;
    }
    static final class Csv implements Closeable {
        final BufferedWriter out;
        Csv(Path file,Object... names)throws IOException{out=Files.newBufferedWriter(file);row(names);}
        void row(Object... fields)throws IOException{
            var values=new StringJoiner(",");
            for(Object v:fields){
                String s=Objects.toString(v,"");
                values.add(s.matches("(?s).*[\",\\r\\n].*")?"\""+s.replace("\"","\"\"")+"\"":s);
            }
            out.write(values.toString());out.newLine();
        }
        public void close()throws IOException{out.close();}
    }
}
