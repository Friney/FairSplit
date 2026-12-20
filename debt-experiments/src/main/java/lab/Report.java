package lab;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import static lab.Stats.*;
import static lab.Store.Csv;
import static lab.Config.require;

final class Report {
    record Key(int n,String factor,String level,String method){}
    record Point(Key key,int graphs,int runs,Double time,Double quality,Double transfers,double valid,double timeout){}
    record Pair(String family,boolean check,Double time,Double quality,Features features){}
    record Reference(int value,String source){}
    final Map<Key,Group> groups=new LinkedHashMap<>();
    final Map<Key,List<Pair>> pairs=new LinkedHashMap<>();
    final Map<Key,Set<String>> unique=new HashMap<>();
    final List<Point> points=new ArrayList<>();
    final Map<String,Reference> external=new HashMap<>();
    final Config c;
    final Path out;
    final Runner runner;
    Report(Path dir,Path out)throws IOException{
        this.out=out;c=Runner.config(dir);runner=new Runner(dir,c,()->false,s->{});
        var m=Store.read(dir.resolve("manifest.json"),Map.class);
        require(m.get("configHash").equals(Store.hash(Store.json.toJson(c))),"Конфигурация изменена");
    }
    void reference(Path other)throws IOException{
        var manifest=Store.read(other.resolve("manifest.json"),Map.class);
        Store.save(out.resolve("reference.json"),Map.of("signature",manifest.get("signature"),"start",manifest.get("start"),"os",manifest.get("os")));
        new Report(other,out).runner.scan(rows->{
            for(var e:rows)if(e.result().proven())record(external,e.result().checksum(),new Reference(e.result().count(),"external-"+e.result().proof()));
        });
    }
    static void record(Map<String,Reference> refs,String hash,Reference r){
        var old=refs.putIfAbsent(hash,r);require(old==null || old.value==r.value,"Конфликт эталонов");
    }
    void generate()throws IOException{
        Files.createDirectories(out);
        if(!out.toAbsolutePath().normalize().equals(runner.dir.toAbsolutePath().normalize())){
            require(!Files.exists(out.resolve("raw")),"Укажите отдельный каталог для отчёта");
            Store.save(out.resolve("config.json"),c);
            Store.save(out.resolve("manifest.json"),Files.readString(runner.dir.resolve("manifest.json")));
        }
        try(var runs=new Csv(out.resolve("runs.csv"),"datasetId","familyId","split","sha256","n","factor","level","method","repeat","seed","options","budgetMs","stop","valid","T","proof","solver","bound","gap","totalNs","internalNs","searchNs","externalCheckNs","iterations","firstRecordedNs","bestRecordedNs","overMs","optimum","source","match","quality","aboveBest","aboveLower","detail","variables","diagnostics");
            var features=new Csv(out.resolve("features.csv"),"datasetId","familyId","seed","feature","value","ns");
            var history=new Csv(out.resolve("history.csv"),"familyId","job","method","ns","T");
            var comparison=new Csv(out.resolve("comparison.csv"),"datasetId","factor","level","repeat","budgetMs","valid","completed","bestT","leadersByT","fastestCompleted","advantageT","note","split","leadTimeNs","features","costBelowTimeGap")){
            runner.scan(rows->{
                var refs=new HashMap<String,Reference>();var best=new HashMap<String,Integer>();
                Set<String> seen=new HashSet<>();
                for(var e:rows){
                    var t=e.result();String h=t.checksum();
                    if(t.valid())best.merge(h,t.count(),Math::min);
                    if(t.proven())record(refs,h,new Reference(t.count(),t.method()+"-"+t.proof()));
                    if(external.containsKey(h))record(refs,h,external.get(h));
                }
                Map<Key,Group> local=new LinkedHashMap<>();
                Map<Key,Runner.Input> datasets=new HashMap<>();
                Map<String,Runner.Input> inputs=new HashMap<>();
                Map<String,List<Adapter.Trial>> races=new LinkedHashMap<>();
                for(var e:rows){
                    var j=e.job();var t=e.result();var d=e.input().data();var f=e.input().features();
                    var v=j.variant();var key=new Key(j.size(),v.factor(),v.level(),t.method().name());
                    if(seen.add(d.datasetId()))for(String name:f.nanos().keySet())
                        features.row(d.datasetId(),d.familyId(),d.seed(),name,f.values().get(name),f.nanos().get(name));
                    Reference ref=refs.get(t.checksum());
                    Integer optimum=ref==null?null:ref.value;
                    for(var h:t.history())history.row(d.familyId(),e.number(),t.method(),h.elapsedNanos(),h.transfers());
                    runs.row(d.datasetId(),d.familyId(),d.holdout()?"check":"explore",t.checksum(),j.size(),v.factor(),v.level(),t.method(),j.repeat(),t.seed(),t.params(),t.budgetMs(),t.stop(),t.valid(),t.count(),t.proof(),t.solver(),t.bound(),t.gap(),t.elapsed(),t.internal(),t.search(),t.validation(),t.iterations(),
                            t.history().isEmpty()?null:t.history().getFirst().elapsedNanos(),t.history().isEmpty()?null:t.history().getLast().elapsedNanos(),
                            t.ms()==null?null:Math.max(0,t.ms()-t.budgetMs()),optimum,ref==null?null:ref.source,
                            ref==null||!t.valid()?null:optimum.equals(t.count()),quality(optimum,t.count()),
                            t.valid()?t.count()-best.get(t.checksum()):null,t.valid()?t.count()-f.num("lower"):null,t.detail(),
                            key.method.equals("EXACT")?2*f.num("D")*f.num("C"):null,t.diagnostics()==null?null:Store.json.toJson(t.diagnostics()));
                    local.computeIfAbsent(key,k->new Group()).add(t,optimum);
                    groups.computeIfAbsent(key,k->new Group()).add(t,optimum);
                    datasets.put(key,e.input());inputs.put(d.datasetId(),e.input());
                    unique.computeIfAbsent(key,k->new HashSet<>()).add(d.checksum());
                    String id=d.datasetId()+"|"+v.factor()+"|"+v.level()+"|"+j.repeat()+"|"+t.budgetMs();
                    races.computeIfAbsent(id,k->new ArrayList<>()).add(t);
                }
                for(var entry:local.entrySet()){
                    var k=entry.getKey();var g=entry.getValue();var in=datasets.get(k);
                    pairs.computeIfAbsent(k,a->new ArrayList<>()).add(new Pair(in.data().familyId(),in.data().holdout(),mean(g.times),mean(g.qualities),in.features()));
                }
                for(var item:races.entrySet()){
                    String[] id=item.getKey().split("\\|");
                    var list=item.getValue();
                    var ok=list.stream().filter(t->t.valid() && (t.stop().equals("COMPLETED")||t.stop().equals("ITERATIONS")))
                            .sorted(Comparator.comparingInt(Adapter.Trial::count)).toList();
                    Integer score=ok.isEmpty()?null:ok.getFirst().count();
                    var leaders=ok.stream().filter(t->t.count().equals(score)).map(t->t.method().name()).sorted().toList();
                    var input=inputs.get(id[0]);
                    var times=ok.stream().mapToLong(Adapter.Trial::elapsed).sorted().toArray();
                    Long gap=times.length>1?times[1]-times[0]:null;
                    var cheap=new ArrayList<String>();
                    if(gap!=null)input.features().nanos().forEach((name,ns)->{
                        if(ns<gap && input.features().values().containsKey(name))cheap.add(name);
                    });
                    comparison.row(id[0],id[1],id[2],id[3],id[4],list.stream().filter(Adapter.Trial::valid).count(),ok.size(),score,leaders,
                            ok.stream().min(Comparator.comparingLong(Adapter.Trial::elapsed)).map(Adapter.Trial::method).orElse(null),
                            ok.size()<2?null:ok.get(1).count()-score,ok.size()<2?"нет сравнения":leaders.size()>1?"равны":"единичный запуск",
                            input.data().holdout()?"check":"explore",gap,Store.json.toJson(input.features().values()),gap==null?null:cheap);
                }
            });
        }
        var md=new StringBuilder("# FairSplit · измерения\n\nЗадач "+runner.plan.total+". Бюджет базы "+c.budgetMs+" мс. Подробности в config.json и manifest.json серии.\n\nn | фактор | уровень | метод | графов | T | время, мс | качество, % | тайм-ауты, %\n---|---|---|---|---|---|---|---|---\n");
        try(var csv=new Csv(out.resolve("summary.csv"),"n","factor","level","method","uniqueGraphs","families","runs","repeats","completed","meanMs","medianMs","p95Ms","p99Ms","tails","meanT","meanQuality","validShare","proofShare","known","matchShareKnown","timeoutShare","skipShare","overShare","errors","qualityN")){
            for(var entry:groups.entrySet()){
                var k=entry.getKey();var g=entry.getValue();double all=g.all;
                var times=sorted(g.times);int graphs=unique.get(k).size();
                var p=new Point(k,graphs,g.all,mean(g.times),mean(g.qualities),mean(g.counts),g.valid/all,g.timeout/all);
                points.add(p);
                csv.row(k.n,k.factor,k.level,k.method,graphs,pairs.get(k).size(),g.all,c.repeats,g.finished,p.time,percentile(times,.5),percentile(times,.95),percentile(times,.99),Math.min(graphs,times.length)<100?"малая выборка":"описательно",p.transfers,p.quality,p.valid,g.proof/all,g.known,Features.div(g.hits,g.known),p.timeout,g.skip/all,g.over/all,g.errors,g.qualities.size());
                md.append(k.n+" | "+k.factor+" | "+k.level+" | "+k.method+" | "+graphs+" | "+fmt(p.transfers)+" | "+fmt(p.time)+" | "+fmt(p.quality)+" | "+fmt(100*p.timeout)+"\n");
            }
        }
        md.append("\nВремя только завершившихся с планом. T для всех проверенных планов, качество только при доказанном эталоне. Прочерк означает отсутствие данных. При менее 100 независимых примерах хвосты ненадёжны. Лидеры в comparison.csv описывают отдельные графы при равном бюджете. Гипотезы о причинах требуют новых парных серий.\n");
        Store.save(out.resolve("report.md"),md.toString());
        Store.save(out.resolve("points.json"),points);
        new Effects(this).write();
        Charts.export(points,out);
    }
}
