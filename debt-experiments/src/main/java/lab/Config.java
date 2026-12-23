package lab;

import static com.friney.settlement.Settlement.*;
import java.util.*;

final class Config {
    String preset="graph", distribution="uniform", mode="base";
    int[] sizes={10};
    int graphs=1,repeats=1,warmup=1,workers=1,maxVariables=20000,memoryMB=256,triplesLimit=0;
    long seed=20261220, algorithmSeed=20261220, budgetMs=1000, bootstrapSeed=71;
    double practicalMs=1, practicalQuality=1;
    Method[] methods={Method.GREEDY,Method.EXACT,Method.GA,Method.SA};
    int records=-1,edges=-1,mutual=0,cycles=0,length=3,zeros=0,pairs=0,groups=1, D=-1,C=-1;
    long min=100,max=10000,step=1,cycleAmount=100,purchase=10001;
    int payer=0;
    int[] buyers={0,1,2,3,4};
    double density=-1, repeat=0;
    int generations=100,interval=100,steps=10000;
    double temperature=1,cooling=.95;
    Map<String,double[]> factors=new LinkedHashMap<>();
    int samples=0;
    boolean fixed=false;
    boolean hybridCalibration=false;
    transient boolean implicitBudget=true;
    static final Map<String,String> names=new LinkedHashMap<>();
    static {
        String[] ids={"demo","graph","balances","payer","pairs","repeat","density","known","shopping","published"};
        String[] labels={"Сложный пример для Greedy","Случайные долги","Заданные балансы","Один плательщик","Много точных пар","Повторяющиеся суммы","Одинаковые балансы при разной плотности","Известный оптимум","Совместные покупки","Haglin и Ford · 28"};
        for(int i=0;i<ids.length;i++) names.put(ids[i],labels[i]);
    }
    static Config preset(String id){
        Config c=new Config(); c.preset=id;
        switch(id){
            case "demo" -> c.sizes=new int[]{5};
            case "published" -> {c.sizes=new int[]{28};c.budgetMs=5000;c.methods=new Method[]{Method.GREEDY,Method.EXACT};}
            case "repeat" -> c.repeat=1;
            case "density" -> {c.mode="one";c.factors.put("cycles",new double[]{0,3,10});}
        }
        return c;
    }
    Config copy(){return Store.parse(Store.json.toJson(this),Config.class);}
    static void require(boolean ok,String msg){if(!ok)throw new IllegalArgumentException(msg);}
    void check(){
        require(names.containsKey(preset),"Неизвестный сценарий");
        require(Set.of("base","one","grid","random","settings").contains(mode),"Неизвестный режим");
        require(graphs>0 && repeats>0 && warmup>=0 && sizes.length>0 && methods.length>0,"Проверьте размеры, методы и повторы");
        require(new HashSet<>(List.of(methods)).size()==methods.length && Arrays.stream(sizes).distinct().count()==sizes.length,"Повтор метода или размера");
        require(budgetMs>0 && budgetMs<=31536000000L && maxVariables>=2 && maxVariables<=200000 && memoryMB>0 && triplesLimit>=0 && triplesLimit<=300,"Проверьте бюджет, память, переменные и лимит троек (0…300)");
        require(practicalMs>=0 && practicalQuality>=0,"Пороги неотрицательны");
        require(mode.equals("base")==factors.isEmpty(),"Укажите факторы только для факторной серии");
        for(var e:factors.entrySet())require(e.getValue().length>0 && Arrays.stream(e.getValue()).distinct().count()==e.getValue().length,"Пустой ряд или повторы "+e.getKey());
        new Ga(generations);new Sa(temperature,cooling,interval,steps);new Exact(maxVariables/2,workers);
    }
    Options options(Method m){return switch(m){
        case GREEDY -> new Greedy();
        case EXACT -> new Exact(maxVariables/2,workers);
        case DP -> new Dp(memoryMB);
        case BNB -> new Bnb(memoryMB);
        case HYBRID -> new Hybrid(hybridCalibration);
        case GA -> new Ga(generations);
        case SA -> new Sa(temperature,cooling,interval,steps);
    };}
}
