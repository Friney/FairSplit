package lab;

import java.util.*;
import java.util.stream.*;
import static lab.Data.Edge;
import static lab.Config.require;

final class Generator {
    final Config c;
    final Random r;
    final int n;
    final List<Edge> edges=new ArrayList<>();
    Generator(Config c,int n,long seed){this.c=c;this.n=n;r=new Random(seed);}
    void add(int i,int j,long value){require(edges.size()<1000000,"Лимит в миллион записей");edges.add(new Edge(i,j,value));}
    Data make(String family,long seed){
        require(n>=0 && n<=10000 && c.cycles>=0 && c.cycleAmount>0,"Размер 0…10000, число циклов неотрицательно");
        require(c.cycles==0 || c.length>=2 && c.length<=n && (long)c.cycles*c.length<=1000000,"Недопустимая длина или число циклов");
        require(c.min>0 && c.max>=c.min && c.max<=100000000000L && c.step>0,"Проверьте границы сумм и шаг");
        require(c.density==-1 || c.density>=0 && c.density<=1,"Плотность от 0 до 1");
        var ids=IntStream.range(0,n).mapToObj(Integer::toString).toList();
        switch(c.preset){
            case "demo" -> {
                require(n==5,"В демонстрации 5 участников");
                ids=List.of("A","B","C","D","E");
                add(0,4,800);add(1,3,700);add(2,3,500);
            }
            case "published" -> {
                require(n==28,"В примере 28 участников");
                long[] b=new long[28];
                for(int i=0;i<6;i++)b[i]=-(1L<<i);
                b[6]=-63;
                for(int i=7;i<=18;i++)b[i]=-(1L<<i);
                for(int i=0;i<3;i++)b[19+i]=3L<<(2*i);
                for(int i=0;i<6;i++)b[22+i]=(3L<<(7+2*i))+(1L<<i);
                for(int i=1;i<n;i++)add(b[i]<0?i:0,b[i]<0?0:i,100*Math.abs(b[i]));
            }
            case "shopping" -> {
                require(c.payer>=0 && c.payer<n && c.buyers.length>0 && c.purchase>0 &&
                        Arrays.stream(c.buyers).distinct().count()==c.buyers.length,"Проверьте плательщика, стоимость и состав покупки");
                for(int i=0;i<c.buyers.length;i++){
                    int b=c.buyers[i];require(b>=0 && b<n,"Неизвестный покупатель");
                    long part=c.purchase/c.buyers.length+(i<c.purchase%c.buyers.length?1:0);
                    if(b!=c.payer && part>0)add(b,c.payer,part);
                }
            }
            case "graph" -> graph();
            default -> balances();
        }
        var base=Data.create(family,seed,ids,edges,c);
        if(!c.preset.equals("graph") && c.density>=0)densify();
        for(int i=0;i<c.cycles;i++){
            var order=new ArrayList<Integer>();
            for(int j=0;j<n;j++)order.add(j);
            Collections.shuffle(order,r);
            for(int j=0;j<c.length;j++)add(order.get(j),order.get((j+1)%c.length),c.cycleAmount);
        }
        if(edges.size()==base.debts().size())return base;
        Data changed=Data.create(family,seed,ids,edges,c);
        require(Arrays.equals(base.balances(),changed.balances()),"Нарушен инвариант балансов");
        return changed;
    }
    void densify(){
        int cap=n*(n-1),target=(int)Math.round(c.density*cap);
        var used=new HashSet<Integer>();
        for(var e:edges)used.add(e.from()*n+e.to());
        require(target>=used.size() && target<=990000,"Целевая плотность ниже исходной или превышает лимит");
        for(int i=0;i<n && used.size()<target;i++)for(int j=i+1;j<n && used.size()<target;j++){
            if(used.contains(i*n+j) && used.contains(j*n+i))continue;
            add(i,j,c.cycleAmount);add(j,i,c.cycleAmount);
            used.add(i*n+j);used.add(j*n+i);
        }
    }
    void graph(){
        int cap=n*(n-1);
        require(c.edges>=-1 && c.records>=-1 && (c.edges<0 || c.density<0),"Задайте либо направления, либо плотность");
        int m=c.edges>=0?c.edges:c.density>=0?(int)Math.round(c.density*cap):Math.min(2*n,cap/2);
        int count=c.records<0?m:c.records;
        require(count+(long)c.cycles*c.length<=1000000,"Записи вместе с циклами превышают миллион");
        require(m<=cap && count>=m && count<=1000000 && (m>0 || count==0),"Нужно 0 ≤ рёбра ≤ n(n−1), записей не меньше числа рёбер");
        require(c.mutual>=0 && 2L*c.mutual<=m && m-c.mutual<=cap/2,"Несовместимы число рёбер и взаимных пар");
        require(Set.of("round","uniform","large").contains(c.distribution),"Неизвестное распределение");
        long first=c.min,step=c.step;
        if(c.distribution.equals("round")){
            int k=0;
            while(k<100 && (c.min+k*(step%100))%100!=0)k++;
            require(k<100 && k<=(c.max-c.min)/step,"Нет целых рублей на сетке");
            first+=k*step;
            step=step>c.max?c.max+1:step*100/Features.gcd(step,100);
        }
        int size=m-c.mutual;
        Set<Integer> chosen=new LinkedHashSet<>();
        for(int j=cap/2-size;j<cap/2;j++)if(!chosen.add(r.nextInt(j+1)))chosen.add(j);
        int index=0;
        for(int code:chosen){
            int b=(int)((1+Math.sqrt(1+8L*code))/2),a=code-b*(b-1)/2;
            boolean flip=r.nextBoolean();
            add(flip?a:b,flip?b:a,1);
            if(index++<c.mutual)add(flip?b:a,flip?a:b,1);
        }
        while(edges.size()<count)edges.add(edges.get(r.nextInt(m)));
        for(int i=0;i<count;i++){
            Edge e=edges.get(i);
            long steps=(c.max-first)/step;
            if(c.distribution.equals("large") && r.nextDouble()<.95)steps/=10;
            edges.set(i,new Edge(e.from(),e.to(),first+step*r.nextLong(steps+1)));
        }
    }
    void balances(){
        require(c.groups>=0 && c.pairs>=0,"Отрицательное число групп или пар");
        int active=n-c.zeros;
        require(c.zeros>=0 && active>=0 && c.repeat>=0 && c.repeat<=1,"Проверьте нули и вероятность повтора");
        int d=c.D>=0?c.D:c.C>=0?active-c.C:c.preset.equals("payer")?active-1:active/2;
        int k=c.C<0?active-d:c.C;
        require(c.D>=-1 && c.C>=-1 && d>=0 && k>=0 && d+k==active && (active==0 || Math.min(d,k)>0),"D + C + нули должны дать n, нужны обе стороны");
        int p=c.preset.equals("pairs")||c.preset.equals("known")?(d==k?d:Math.min(d,k)-1):c.pairs;
        require(!(d==p && k==p && c.groups>1),"Не осталось участников для дополнительных групп");
        int groups=d==p && k==p?0:c.groups;
        require(p>=0 && p<=Math.min(d,k) && (groups==0 && d==p && k==p || groups>0 && groups<=Math.min(d-p,k-p)),"После точных пар каждой группе нужны должник и кредитор");
        require(!c.preset.equals("payer") || k==1,"Нужен один кредитор");
        long common=amount();
        for(int i=0;i<p;i++)add(i,d+i,r.nextDouble()<c.repeat?common:amount());
        int a=p,b=d+p;
        for(int i=0;i<groups;i++){
            int left=(d-a)/(groups-i),right=(d+k-b)/(groups-i);
            // Связная звезда с двумя центрами внутри каждой заданной группы.
            for(int j=0;j<left;j++)add(a+j,b,r.nextDouble()<c.repeat?common:amount());
            for(int j=1;j<right;j++)add(a,b+j,r.nextDouble()<c.repeat?common:amount());
            a+=left;b+=right;
        }
        if(c.preset.equals("known"))require(edges.size()==Math.max(d,k),"Для сертификата требуется план на нижней границе");
    }
    long amount(){return c.min+c.step*r.nextLong((c.max-c.min)/c.step+1);}
}
