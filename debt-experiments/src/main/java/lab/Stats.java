package lab;

import java.util.*;
import java.util.function.*;
import static lab.Config.require;

final class Stats {
    static Double quality(Integer optimum,Integer count){
        if(optimum==null || count==null)return null;
        require(optimum>=0 && optimum<=count,"Противоречие с эталоном");
        return count==0?100d:100d*optimum/count;
    }
    static Double mean(Collection<Double> a){return a.isEmpty()?null:a.stream().mapToDouble(Double::doubleValue).average().getAsDouble();}
    static Double percentile(double[] sorted,double p){
        if(sorted.length==0)return null;
        double x=p*(sorted.length-1);
        return sorted[(int)x]+(x-(int)x)*(sorted[(int)Math.ceil(x)]-sorted[(int)x]);
    }
    static double[] sorted(Collection<Double> x){return x.stream().mapToDouble(Double::doubleValue).sorted().toArray();}
    record Effect(Double delta,Double low,Double high,String verdict){}
    static Effect effect(List<Double> delta,List<Double> control,long seed,double threshold){
        if(delta.isEmpty() || control!=null && control.isEmpty())return new Effect(null,null,null,"нет пар");
        double estimate=mean(delta)-(control==null?0:mean(control));
        if(delta.size()<2 || control!=null && control.size()<2)return new Effect(estimate,null,null,"мало данных");
        Random r=new Random(seed);double[] resampled=new double[1000];
        double[] a=sorted(delta),b=control==null?null:sorted(control);
        for(int i=0;i<resampled.length;i++)resampled[i]=sample(a,r)-(b==null?0:sample(b,r));
        Arrays.sort(resampled);
        double lo=percentile(resampled,.025),hi=percentile(resampled,.975);
        String label=delta.size()<5 || b!=null && b.length<5?"мало данных":
                lo>threshold || hi< -threshold?"заметно":lo>=-threshold && hi<=threshold?"малый эффект":"неопределённо";
        return new Effect(estimate,lo,hi,label);
    }
    static double sample(double[] a,Random r){
        double sum=0;for(int i=0;i<a.length;i++)sum+=a[r.nextInt(a.length)];return sum/a.length;
    }
    static final class Group {
        final List<Double> times=new ArrayList<>(),counts=new ArrayList<>(),qualities=new ArrayList<>();
        int all,valid,proof,known,hits,timeout,skip,over,finished,errors;
        void add(Adapter.Trial t,Integer optimum){
            all++;
            if(t.timeout())timeout++;
            if(t.skipped())skip++;
            if(t.elapsed()!=null && t.ms()>t.budgetMs())over++;
            if(t.proven())proof++;
            if(optimum!=null)known++;
            if(t.valid()){
                valid++;counts.add((double)t.count());
                if(optimum!=null){
                    qualities.add(quality(optimum,t.count()));
                    if(optimum.equals(t.count()))hits++;
                }
                if(t.stop().equals("COMPLETED") || t.stop().equals("ITERATIONS")){
                    times.add(t.ms());finished++;
                }
            }else if(!t.timeout() && !t.skipped())errors++;
        }
    }
    static String fmt(Double d){return d==null?"—":String.format(Locale.ROOT,"%.4f",d);}
}
