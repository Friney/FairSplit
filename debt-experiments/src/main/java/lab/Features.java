package lab;

import java.util.*;
import java.util.function.Supplier;
import java.util.stream.*;

record Features(Map<String,Double> values,Map<String,Long> nanos){
    static long gcd(long a,long b){while(b!=0){long t=a%b;a=b;b=t;}return a;}
    static Double div(double a,double b){return b==0?null:a/b;}
    int num(String k){return values.get(k).intValue();}
    void put(String k,Supplier<Number> f){
        long t=System.nanoTime();Number x=f.get();nanos.put(k,System.nanoTime()-t);
        if(x!=null)values.put(k,x.doubleValue());
    }
    static Features of(Data data,int limit){
        var f=new Features(new LinkedHashMap<>(),new LinkedHashMap<>());
        int n=data.ids().size(),m=data.debts().size();
        f.put("n",()->n);f.put("records",()->m);
        var arcs=new HashSet<Long>();
        f.put("edges",()->{for(var e:data.debts())arcs.add((long)n*e.from()+e.to());return arcs.size();});
        f.put("density",()->div(arcs.size(),n*(n-1)));
        f.put("mutual",()->div(arcs.stream().filter(e->arcs.contains(e%n*n+e/n)).count(),arcs.size()));
        f.put("duplicates",()->div(m-arcs.size(),m));
        f.put("components",()->components(data));
        long start=System.nanoTime();long[] b=data.balances();
        long[] x=Arrays.stream(b).filter(v->v!=0).map(Math::abs).toArray();
        f.nanos.put("balances",System.nanoTime()-start);
        f.put("active",()->x.length);
        f.put("D",()->Arrays.stream(b).filter(v->v<0).count());
        f.put("C",()->Arrays.stream(b).filter(v->v>0).count());
        int d=f.num("D"),c=f.num("C");
        f.put("zeroShare",()->div(n-x.length,n));f.put("ratio",()->div(d,c));
        f.put("debtorShare",()->div(d,x.length));
        f.put("gross",()->data.debts().stream().mapToLong(Data.Edge::cents).sum());
        f.put("net",()->Arrays.stream(b).filter(v->v>0).sum());
        f.put("lower",()->Math.max(d,c));f.put("upper",()->Math.max(0,x.length-1));
        f.put("width",()->f.num("upper")-f.num("lower"));
        f.put("pairs",()->{
            var freq=new HashMap<Long,Integer>();
            for(long v:b)if(v!=0)freq.merge(v,1,Integer::sum);
            return freq.entrySet().stream().filter(e->e.getKey()>0).mapToInt(e->Math.min(e.getValue(),freq.getOrDefault(-e.getKey(),0))).sum();
        });
        f.put("pairShare",()->div(2*f.num("pairs"),x.length));
        f.put("unique",()->Arrays.stream(x).distinct().count());
        f.put("repeat",()->div(x.length-f.num("unique"),x.length));
        f.put("median",()->{
            if(x.length==0)return null;
            long[] sorted=x.clone();Arrays.sort(sorted);
            return sorted[x.length/2]*.5+sorted[(x.length-1)/2]*.5;
        });
        f.put("mean",()->x.length==0?null:Arrays.stream(x).asDoubleStream().average().getAsDouble());
        f.put("sd",()->x.length==0?null:Math.sqrt(Arrays.stream(x).mapToDouble(v->Math.pow(v-f.values.get("mean"),2)).average().getAsDouble()));
        f.put("cv",()->x.length==0?null:f.values.get("sd")/f.values.get("mean"));
        f.put("maxD",()->div(-Arrays.stream(b).min().orElse(0),f.values.get("net")));
        f.put("maxC",()->div(Arrays.stream(b).max().orElse(0),f.values.get("net")));
        f.put("gcd",()->x.length==0?null:Arrays.stream(x).reduce(0,Features::gcd));
        if(limit>0 && x.length<=limit)f.put("triples",()->{
            long[] y=Arrays.stream(b).filter(v->v!=0).toArray();int count=0;
            for(int i=0;i<y.length;i++)for(int j=0;j<i;j++)for(int k=0;k<j;k++)
                if(y[i]+y[j]+y[k]==0)count++;
            return count;
        });
        return f;
    }
    static int root(int[] a,int i){while(a[i]!=i){a[i]=a[a[i]];i=a[i];}return i;}
    static int components(Data data){
        int count=data.ids().size();int[] a=IntStream.range(0,count).toArray();
        for(var e:data.debts()){
            int i=root(a,e.from()),j=root(a,e.to());
            if(i!=j){a[i]=j;count--;}
        }
        return count;
    }
}
