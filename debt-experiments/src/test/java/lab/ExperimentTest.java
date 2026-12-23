package lab;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.stream.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static com.friney.settlement.Settlement.*;

class ExperimentTest {
    @TempDir Path tmp;
    @Test void hybridControls() throws Exception {
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            var app = new DesktopApp();
            app.tabs.setSelectedIndex(1);
            assertTrue(app.checks.stream().anyMatch(c -> c.getActionCommand().equals("HYBRID")));
            assertEquals("100",app.budget.getText());
            assertFalse(app.calibration.isSelected());
        });
    }
    @Test void legacyForecast() throws Exception {
        String legacy = "{\"hybridForecast\":\"MEDIAN\"}";
        Files.writeString(tmp.resolve("config.json"),legacy);
        Store.save(tmp.resolve("manifest.json"), Map.of("configHash", Store.hash(legacy)));
        assertNotNull(new Report(tmp,tmp));
        Files.writeString(tmp.resolve("config.json"),legacy.replace("MEDIAN","P95"));
        assertThrows(IllegalArgumentException.class,()->new Report(tmp,tmp));
        Files.writeString(tmp.resolve("config.json"),legacy);
        assertThrows(IllegalArgumentException.class,()->Runner.config(tmp));
        assertThrows(IllegalArgumentException.class,()->Main.cli("compare","--forecast","MEDIAN"));
        assertFalse(Store.json.toJson(Store.parse(legacy.replace("MEDIAN","P95"),Config.class)).contains("hybridForecast"));
    }
    @Test void catalogPreview() throws Exception {
        var rows=Views.catalog();
        assertArrayEquals(new String[]{"feature","Название","Формула","Область","Сложность","Стоимость"},rows.getFirst());
        assertEquals("Участники",rows.get(1)[1]);
        assertTrue(rows.stream().allMatch(r->r.length==6));
        Path csv=Files.writeString(tmp.resolve("runs.csv"),"id,label\n1,\"A,B\"\n");
        assertArrayEquals(new String[]{"1","A,B"},Views.preview(csv).get(1));
    }
    @Test void presets(){
        for(String id:Config.names.keySet()){
            Config c=Config.preset(id);Data d=Runner.generate(c);
            assertEquals(Store.json.toJson(d),Store.json.toJson(Runner.generate(c)));
            assertEquals(0,Arrays.stream(d.balances()).sum());
            if(id.equals("known"))assertEquals(Features.of(d,0).num("lower"),d.debts().size());
        }
    }
    @Test void exactCents(){
        Config c=Config.preset("shopping");c.purchase=10001;c.payer=6;
        assertArrayEquals(new long[]{-2001,-2000,-2000,-2000,-2000,0,10001,0,0,0},Runner.generate(c).balances());
        c.buyers=new int[]{6,0};assertEquals(5000,Runner.generate(c).balances()[6]);
    }
    @Test void directed(){
        Config c=new Config();c.edges=30;c.records=50;c.mutual=6;c.distribution="round";
        Data d=Runner.generate(c);Features f=Features.of(d,0);
        assertEquals(30,f.num("edges"));assertEquals(50,f.num("records"));
        assertEquals(.4,f.values().get("mutual"));assertEquals(.4,f.values().get("duplicates"));
        assertTrue(d.debts().stream().allMatch(e->e.cents()%100==0));
        c.cycles=10;assertArrayEquals(d.balances(),Runner.generate(c).balances());
    }
    @Test void invalid(){
        Config c=new Config();c.edges=91;
        assertThrows(IllegalArgumentException.class,()->Runner.generate(c));
        c.edges=60;assertThrows(IllegalArgumentException.class,()->Runner.generate(c));
        c.preset="balances";c.D=3;c.pairs=3;assertThrows(IllegalArgumentException.class,()->Runner.generate(c));
        c.cooling=1;assertThrows(IllegalArgumentException.class,()->new Plan(c));
        assertThrows(IllegalArgumentException.class,()->Store.parse("{\"bogus\":1}",Config.class));
    }
    @Test void multiplicity(){
        var c=Config.preset("pairs");c.repeat=1;c.cycles=3;
        var d=Runner.generate(c);var f=Features.of(d,10);
        assertEquals(5,f.num("pairs"));assertEquals(1,f.num("unique"));assertEquals(0,f.num("triples"));
        assertFalse(Features.of(d,9).values().containsKey("triples"));
        c=Config.preset("graph");c.sizes=new int[]{0};
        f=Features.of(Runner.generate(c),0);
        assertEquals(0,f.num("lower"));assertFalse(f.values().containsKey("median"));
    }
    @Test void numbers(){
        assertNull(Stats.quality(null,21));assertEquals(100,Stats.quality(0,0));
        var t=new Adapter.Trial("id",Method.EXACT,1,"",5000,"TIME_LIMIT","NONE","FEASIBLE",20d,3d,"",5000000000L,null,null,null,null,
                Collections.nCopies(23,new Adapter.Payment("A","B",java.math.BigDecimal.ONE)),List.of(),null);
        Stats.Group g=new Stats.Group();g.add(t,21);
        assertEquals(91.30,Stats.mean(g.qualities),.005);assertFalse(t.proven());assertEquals(1,g.timeout);assertEquals(0,g.proof);
        assertEquals(2.5,Stats.percentile(new double[]{1,2,3,4},.5));
        var effect=Stats.effect(Collections.nCopies(10,2d),null,71,1);
        assertEquals(2,effect.low());assertEquals(effect.low(),effect.high());
    }
    @Test void grid()throws Exception{
        try(var files=Files.list(Path.of("debt-experiments/src/main/resources/configs"))){
            for(var path:files.toList()){
                String id=path.getFileName().toString().replace(".json","");
                var c=Store.config("builtin:"+id);
                assertEquals(Store.json.toJson(Store.config(path.toString())),Store.json.toJson(c));
                var p=new Plan(c);
                for(int i=0;i<c.sizes.length;i++)for(var v:p.bySize.get(i))
                    new Generator(v.c(),c.sizes[i],42).make("family",42);
            }
        }
    }
    @Test void families(){
        Config c=new Config();c.graphs=90;
        Plan p=new Plan(c);var a=new HashSet<String>();var b=new HashSet<String>();
        for(int i=0;i<90;i++){
            var d=new Generator(c,10,p.seed(i)).make(p.family(i),p.seed(i));
            (d.holdout()?a:b).add(d.familyId());
        }
        assertTrue(!a.isEmpty()&&!b.isEmpty()&&Collections.disjoint(a,b));
    }
    @Test void limits(){
        Config c=Config.preset("demo");c.maxVariables=2;
        Data d=Runner.generate(c);var t=Adapter.run(d,Features.of(d,0),c,Method.EXACT,0,()->false);
        assertEquals("MODEL_LIMIT",t.stop());assertNull(t.ms());assertNull(t.count());
        assertEquals("CANCELLED",Adapter.run(d,Features.of(d,0),c,Method.SA,0,()->true).stop());
    }
    @Test void exactMethodsImportAndResume()throws Exception{
        var c=Config.preset("demo");c.methods=new Method[]{Method.DP,Method.BNB};
        var source=Runner.generate(c);
        var saved=Runner.trial(tmp,0,0);
        var runner=new Runner(tmp,c,()->Files.exists(saved),s->{});
        assertFalse(runner.execute(false,source));
        var time=Files.getLastModifiedTime(saved);
        assertEquals(0,Main.cli("resume","--input",tmp.toString()));
        assertEquals(time,Files.getLastModifiedTime(saved));
        runner.scan(rows->{
            assertEquals(2,rows.size());
            for(var row:rows){
                assertEquals(source.checksum(),row.result().checksum());
                assertNotNull(row.result().diagnostics());
                assertTrue(row.result().proven());
                assertEquals(3,row.result().count());
            }
        });
        assertTrue(Files.exists(tmp.resolve("quality-n.png")));
    }
    @Test void checkpoint()throws Exception{
        var c=Config.preset("demo");c.warmup=0;
        var first=Runner.trial(tmp,0,0);
        var runner=new Runner(tmp,c,()->Files.exists(first),s->{});
        assertFalse(runner.execute(false,null));var time=Files.getLastModifiedTime(first);
        assertTrue(new Runner(tmp,c,()->false,s->{}).execute(true,null));
        assertEquals(time,Files.getLastModifiedTime(first));
        AtomicInteger n=new AtomicInteger();runner.scan(es->n.addAndGet(es.size()));assertEquals(4,n.get());
        c.repeats=2;
        assertThrows(IllegalArgumentException.class,()->new Runner(tmp,c,()->false,s->{}).execute(true,null));
    }
    @Test void cliAndDesktop()throws Exception{
        String input=tmp.resolve("вход 1").toString(),out=tmp.resolve("output").toString();
        assertEquals(Store.json.toJson(Store.config("debt-experiments/configs/demo.json")),Store.json.toJson(Store.builtin("demo")));
        assertEquals(0,Main.cli("generate","--config","builtin:demo","--out",input));
        assertEquals(0,Main.cli("compare","--input",input,"--out",out,"--algorithms","all"));
        assertEquals(0,Main.cli("analyze","--input",out,"--out",tmp.toString()));
        assertEquals(Files.readString(tmp.resolve("summary.csv")),Files.readString(Path.of(out,"summary.csv")));
        var rows=Views.preview(tmp.resolve("runs.csv"));assertEquals(8,rows.size());
        var checksum=Runner.load(Path.of(input)).checksum();
        try(var paths=Files.list(Path.of(out,"inputs","0"))){
            assertEquals(checksum,Runner.load(paths.findFirst().orElseThrow()).checksum());
        }
        for(var row:rows.subList(1,8)){
            assertEquals(checksum,row[3]);assertEquals("true",row[13]);
            if(row[7].equals("GREEDY"))assertEquals("4",row[14]);
            if(Set.of("EXACT","DP","BNB","HYBRID").contains(row[7])){assertEquals("3",row[14]);assertNotEquals("NONE",row[15]);}
        }
        var ps=Store.read(tmp.resolve("points.json"),Report.Point[].class);
        assertEquals(7,ps.length);assertTrue(Files.readString(tmp.resolve("report.md")).contains("GREEDY"));
        assertEquals(1920,javax.imageio.ImageIO.read(tmp.resolve("time-n.png").toFile()).getWidth());
    }
}
