package lab;

import java.io.*;
import java.util.*;
import static lab.Report.*;
import static lab.Stats.*;

final class Effects {
    final Report r;
    final Config c;
    final List<Row> rows=new ArrayList<>();
    record Row(String factor,String contrast,String method,String metric,String split,int eligible,int n,int controls,
               Effect estimate,Double costNs,String kind){}
    Effects(Report r){this.r=r;c=r.c;}
    Double value(Pair p,String metric){return metric.equals("ms")?p.time():p.quality();}
    void write()throws IOException{
        Map<String,Key> bases=new HashMap<>();
        for(var k:r.pairs.keySet()){
            var base=bases.computeIfAbsent(k.n()+"/"+k.factor()+"/"+k.method(),s->k);
            if(!k.equals(base))paired(k,base);
        }
        if(c.mode.equals("base")){
            for(var m:c.methods){
                var all=r.pairs.entrySet().stream().filter(e->e.getKey().method().equals(m.name())).flatMap(e->e.getValue().stream()).toList();
                for(var name:all.getFirst().features().nanos().keySet())if(!name.equals("balances"))association(name,m.name(),all);
            }
        }
        StringBuilder md=new StringBuilder("# Эффекты FairSplit\n\nИсследовательский анализ. Пороги до запуска ±"+c.practicalMs+" мс и ±"+c.practicalQuality+" п. п. Бутстреп по семействам, 1000 выборок, seed "+c.bootstrapSeed+". Парные разности внутри семейства. Для наблюдений разность верхней и нижней групп по медиане исследовательской части. Разные размеры смешаны, причинного вывода нет. Стоимость в нс без общих вычислений. Прочерк означает отсутствие данных. В скобках 95% интервал.\n\nФактор | диапазон и сравнение | метод | метрика | часть | N / контроль / доступно | эффект | оценка | нс\n---|---|---|---|---|---|---|---|---\n");
        try(var csv=new Store.Csv(r.out.resolve("effects.csv"),"factor","contrast","method","metric","split","eligible","N","controls","coverage","effect","low95","high95","verdict","featureNs","design")){
            for(var a:rows){
                var e=a.estimate;
                csv.row(a.factor,a.contrast,a.method,a.metric,a.split,a.eligible,a.n,a.controls,Features.div(a.n+a.controls,a.eligible),e.delta(),e.low(),e.high(),e.verdict(),a.costNs,a.kind);
                md.append(a.factor+" | "+a.contrast+" | "+a.method+" | "+a.metric+" | "+a.split+" | "+a.n+" / "+a.controls+" / "+a.eligible+" | "+fmt(e.delta())+" ("+fmt(e.low())+", "+fmt(e.high())+") | "+e.verdict()+" | "+fmt(a.costNs)+"\n");
            }
        }
        for(String metric:List.of("ms","quality")){
            var matrix=new LinkedHashMap<String,Map<String,String>>();
            for(Row row:rows)if(row.metric.equals(metric)){
                String id=row.factor+" "+row.contrast+" "+row.split;
                matrix.computeIfAbsent(id,k->new HashMap<>()).put(row.method,fmt(row.estimate.delta())+" "+row.estimate.verdict());
            }
            var header=new ArrayList<String>();header.add("factor");
            r.points.stream().map(p->p.key().method()).distinct().sorted().forEach(header::add);
            try(var csv=new Store.Csv(r.out.resolve("matrix-"+metric+".csv"),header.toArray())){
                for(var e:matrix.entrySet()){
                    csv.row(header.stream().map(h->h.equals("factor")?e.getKey():e.getValue().get(h)).toArray());
                }
            }
        }
        md.append("\n## Проверка переноса\n\nСигналы одного направления с обоими интервалами за порогом и перекрытием интервалов перечислены ниже. Перекрытие не доказывает равенство. Остальные оценки предварительные. Нужны независимые серии с контролем размера, повторными seed и полным покрытием эталонами. Время вычисления признака не доказывает окупаемость.\n\n");
        int signals=0;
        for(int i=0;i+1<rows.size();i+=2){
            var a=rows.get(i);var b=rows.get(i+1);var x=a.estimate;var y=b.estimate;
            if(x.verdict().equals("заметно") && y.verdict().equals("заметно") && x.low()<=y.high() && y.low()<=x.high()){
                signals++;md.append("- "+a.method+" "+a.factor+" "+a.contrast+" "+a.metric+" "+fmt(x.delta())+" → "+fmt(y.delta())+"\n");
            }
        }
        if(signals==0)md.append("Нет сигнала, удовлетворяющего обоим условиям.\n");
        Store.save(r.out.resolve("findings.md"),md.toString());
    }
    void paired(Key k,Key base){
        var controls=new HashMap<String,Pair>();
        for(var p:r.pairs.get(base))controls.put(p.family(),p);
        for(String metric:List.of("ms","quality"))for(boolean check:new boolean[]{false,true}){
            var delta=new ArrayList<Double>();int eligible=0;
            for(var p:r.pairs.get(k))if(p.check()==check){
                eligible++;var b=controls.get(p.family());
                if(b!=null && value(p,metric)!=null && value(b,metric)!=null)delta.add(value(p,metric)-value(b,metric));
            }
            add(k.factor(),"n="+k.n()+" "+k.level()+" − "+base.level(),k.method(),metric,check,eligible,delta,null,null);
        }
    }
    void association(String name,String method,List<Pair> all){
        double[] x=all.stream().filter(p->!p.check()).map(p->p.features().values().get(name)).filter(Objects::nonNull).mapToDouble(d->d).sorted().toArray();
        Double cut=percentile(x,.5);
        var range=all.stream().map(p->p.features().values().get(name)).filter(Objects::nonNull).mapToDouble(d->d).summaryStatistics();
        String contrast=cut==null?"—":fmt(range.getMin())+"…"+fmt(range.getMax())+" > "+fmt(cut)+" против ≤";
        for(String metric:List.of("ms","quality"))for(boolean check:new boolean[]{false,true}){
            List<Double> top=new ArrayList<>(),bottom=new ArrayList<>(),cost=new ArrayList<>();int eligible=0;
            for(Pair p:all)if(check==p.check()){
                eligible++;Double v=p.features().values().get(name);
                if(p.features().nanos().containsKey(name))cost.add((double)p.features().nanos().get(name));
                if(v!=null && cut!=null && value(p,metric)!=null)(v>cut?top:bottom).add(value(p,metric));
            }
            add(name,contrast,method,metric,check,eligible,top,bottom,mean(cost));
        }
    }
    void add(String factor,String label,String method,String metric,boolean check,int eligible,List<Double> a,List<Double> b,Double cost){
        rows.add(new Row(factor,label,method,metric,check?"check":"explore",eligible,a.size(),b==null?0:b.size(),
                effect(a,b,c.bootstrapSeed,metric.equals("ms")?c.practicalMs:c.practicalQuality),cost,b==null?"paired":"association"));
    }
}
