package lab;

import java.util.*;
import static lab.Config.require;

record Data(String datasetId,String familyId,long seed,String checksum,List<String> ids,List<Edge> debts,Config requested){
    record Edge(int from,int to,long cents){}
    Data {
        ids=List.copyOf(ids);debts=List.copyOf(debts);
        require(ids.size()<=10000 && debts.size()<=1000000 && new HashSet<>(ids).size()==ids.size() &&
                ids.stream().noneMatch(String::isBlank),"Некорректные участники или слишком много записей");
        long total=0;
        for(Edge e:debts){
            require(e.from!=e.to && Math.min(e.from,e.to)>=0 && Math.max(e.from,e.to)<ids.size() && e.cents>0,"Недопустимый долг");
            total=Math.addExact(total,e.cents);
        }
        require(checksum.equals(sum(ids,debts)) && datasetId.equals(key(familyId,seed,checksum)),"Контрольная сумма не совпала");
    }
    static String sum(List<String> ids,List<Edge> debts){return Store.hash(Store.json.toJson(List.of(ids,debts)));}
    static String key(String family,long seed,String sum){return Store.hash(family+":"+seed+":"+sum).substring(0,24);}
    static Data create(String family,long seed,List<String> ids,List<Edge> debts,Config c){
        String h=sum(ids,debts);return new Data(key(family,seed,h),family,seed,h,ids,debts,c.copy());
    }
    long[] balances(){
        long[] b=new long[ids.size()];
        for(Edge e:debts){b[e.from]-=e.cents;b[e.to]+=e.cents;}
        return b;
    }
    boolean holdout(){return Math.floorMod(familyId.hashCode(),4)==0;}
}
