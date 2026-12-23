package lab;

import com.friney.debtoptimizer.*;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.*;
import java.util.function.BooleanSupplier;
import static com.friney.settlement.Settlement.*;

final class Adapter {
    record Payment(String from,String to,BigDecimal amount){}
    record Trial(String checksum,Method method,long seed,String params,long budgetMs,String stop,String proof,
                 String solver,Double bound,Double gap,String detail,Long elapsed,Long internal,Long search,
                 Long validation,Integer iterations,List<Payment> plan,List<Improvement> history,Diagnostics diagnostics){
        boolean valid(){return plan!=null;}
        Integer count(){return valid()?plan.size():null;}
        boolean proven(){return valid() && !proof.equals("NONE");}
        boolean timeout(){return stop.equals("TIME_LIMIT");}
        boolean skipped(){return Set.of("MODEL_LIMIT","MEMORY_LIMIT","NUMERIC_LIMIT","UNAVAILABLE").contains(stop);}
        Double ms(){return elapsed==null?null:elapsed/1e6;}
        String state(){return stop+" · "+(valid()?proven()?"оптимум доказан":"план проверен, без доказательства":"нет плана");}
    }
    static Trial run(Data data,Features f,Config c,Method method,long seed,BooleanSupplier cancel){
        var opt=c.options(method);
        String params=opt.toString()+(method==Method.GA?" population=100 elite=5 roulette Recomb2 Mut1=0.5":"");
        if(opt instanceof Hybrid h)params+=" P95 "+h.calibration()+" SA(1,0.95,100,40000) BNB(256)";
        long budget=c.fixed && (method==Method.SA || method==Method.GA)?31536000000L:c.budgetMs;
        String reason=null;
        long pairs=(long)f.num("D")*f.num("C");
        if(method==Method.EXACT && pairs>0){
            if(2*pairs>c.maxVariables)reason="MODEL_LIMIT";
            else if(32L*1024*1024+8192L*pairs*c.workers>(long)c.memoryMB*1024*1024)reason="MEMORY_LIMIT";
        }
        String detail="D*C="+pairs;
        Long elapsed=null;
        if(reason==null)try{
            var people=data.ids().stream().map(Participant::new).toList();
            var debts=data.debts().stream().map(e->new OriginalDebt(data.ids().get(e.from()),data.ids().get(e.to()),BigDecimal.valueOf(e.cents(),2).stripTrailingZeros())).toList();
            var req=new Request(people,debts,opt,seed,Duration.ofMillis(budget),cancel,true);
            long start=System.nanoTime();
            Result result=solve(req);
            elapsed=System.nanoTime()-start;
            Long validation=null;List<Payment> payments=null;
            String status=result.stop().name();
            if(result.feasible()){
                var plan=result.plan().orElseThrow();
                start=System.nanoTime();
                var check=DebtValidator.validate(people,debts,plan);
                validation=System.nanoTime()-start;
                if(check.isValid())payments=plan.stream().map(t->new Payment(t.getFromId(),t.getToId(),t.getAmount())).toList();
                else status="INVALID_PLAN";
            }
            var info=result.solver().orElse(null);
            detail=result.detail();
            if(result.diagnostics()!=null && result.diagnostics().hybrid()!=null){
                var h=result.diagnostics().hybrid();
                detail="Hybrid "+h.forecast()+" · r="+h.residual()+" · "+
                        (h.branch()==null?"без поиска":h.branch())+(h.sortThreshold()>0?" · кратность "+h.multiplicity()+"/"+h.sortThreshold()+" · ABS "+h.absSorted():"")+
                        " · план "+h.source()+
                        " · доказательство "+h.certificate()+" · "+detail;
            }
            return new Trial(data.checksum(),method,seed,params,budget,status,result.proof().name(),
                    info==null?null:info.status(),info==null||info.bound().isEmpty()?null:info.bound().getAsDouble(),
                    info==null||info.absoluteGap().isEmpty()?null:info.absoluteGap().getAsDouble(),detail,
                    elapsed,result.totalNanos(),result.searchNanos(),validation,
                    method==Method.GA||method==Method.SA||method==Method.HYBRID?result.iterations():null,payments,result.history(),result.diagnostics());
        }catch(RuntimeException|LinkageError e){reason="ERROR";detail=e.toString();}
        return new Trial(data.checksum(),method,seed,params,budget,reason,"NONE",null,null,null,detail,elapsed,null,null,null,null,null,List.of(),null);
    }
}
