package com.friney.settlement;

import com.friney.debtoptimizer.*;
import java.util.*;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.friney.settlement.Settlement.*;
import static com.friney.settlement.Fixtures.*;

class PartitionTest {
    static final List<Options> pair = List.of(new Bnb(),new Dp());

    @Test void repeatedAndPermuted() {
        int tested=0;
        for(int code=0;code<4096;code++){
            int[] a=new int[6];int sum=0;
            for(int i=0;i<6;i++)sum+=a[i]=new int[]{-2,-1,1,2}[(code>>(2*i))&3];
            if(sum!=0)continue;
            for(var method:pair){
                Request r=balances(method,a);
                var people=new ArrayList<>(r.participants());
                Collections.rotate(people,code%6);
                Result result=OracleTest.checked(new Request(people,r.debts(),method,SEED));
                assertTrue(result.optimal());
            }
            tested++;
        }
        assertTrue(tested>100);
        System.out.println("Ordered repeated vectors="+tested);
    }

    @Test void precisionAndDisconnected(){
        for(var m:pair){
            var input=request(m,debt("A","B","0.00000000000000000031"),debt("C","D","0.00000000000000000031"));
            assertEquals(2,OracleTest.checked(input).count().orElseThrow());
            assertEquals(0,OracleTest.checked(request(m,debt("x","y","1"),debt("y","x","1"))).count().orElseThrow());
            assertTrue(solve(request(m)).optimal());
            assertEquals(3,OracleTest.checked(balances(m,-1,-1,-1,3)).count().orElseThrow());
            assertEquals(Stop.NUMERIC_LIMIT,solve(request(m,debt("a","b","9223372036854775808"))).stop());
            assertEquals(Stop.NUMERIC_LIMIT,solve(request(m,debt("a","b","9223372036854775807"),debt("c","d","1"))).stop());
            assertTrue(solve(request(m,debt("a","b","9223372036854775807"))).optimal());
        }
    }

    static Request even(int n,Options method){
        int[] a=new int[n];
        Arrays.setAll(a,i->i%2==0?1:-1);
        return balances(method,a);
    }

    @Test void capacity(){
        assertThrows(IllegalArgumentException.class,()->new Dp(0));
        assertThrows(IllegalArgumentException.class,()->new Bnb(0));
        var dp=solve(even(20,new Dp()));
        assertEquals(10,dp.count().orElseThrow());
        assertEquals(1048575,dp.diagnostics().masks());
        assertEquals(10485760,dp.diagnostics().transitions());
        assertEquals(Stop.MEMORY_LIMIT,solve(even(20,new Dp(1))).stop());
        assertEquals(Stop.MEMORY_LIMIT,solve(even(500,new Dp())).stop());
        assertEquals(Stop.MODEL_LIMIT,solve(even(500,new Bnb())).stop());
    }

    @Test void demoAndProof(){
        for(var method:pair){
            var r=regression(method);
            var t=solve(new Request(r.participants(),r.debts(),method,SEED,Duration.ofSeconds(1),()->false,true));
            assertTrue(t.optimal());assertEquals(3,t.count().orElseThrow());
            assertNotNull(t.diagnostics().firstPlanNs());
            if(method instanceof Bnb)assertEquals(List.of(4,3),t.history().stream().map(Improvement::transfers).toList());
            var hard=OracleTest.checked(balances(method,-6,-5,4,7));
            assertEquals(method instanceof Bnb?Proof.TREE_EXHAUSTED:Proof.DP_COMPLETE,hard.proof());
        }
    }

    @Test void restorationAndCounters(){
        var dp=even(16,new Dp());
        Run[] current=new Run[1];
        current[0]=new Run(new Request(dp.participants(),dp.debts(),dp.options(),SEED,Duration.ofSeconds(5),
            ()->current[0].masks==65535,true));
        Result incomplete=current[0].execute();
        assertEquals(Stop.CANCELLED,incomplete.stop());assertFalse(incomplete.optimal());assertFalse(incomplete.feasible());
        var bnb=OracleTest.checked(balances(new Bnb(1),-5,-5,-5,-5,3,7,4,6));
        assertTrue(bnb.optimal());assertTrue(bnb.diagnostics().symmetryCuts()>0);
        assertTrue(bnb.diagnostics().boundCuts()>0);assertTrue(bnb.diagnostics().cacheEntries()>0);
        assertTrue(bnb.diagnostics().estimatedBytes()<=1048576);
    }

    @Test void limitsDuringSearch(){
        for(boolean cancel:List.of(true,false)){
            var r=balances(new Bnb(),-6,-5,4,7);
            Run[] ref=new Run[1];
            ref[0]=new Run(new Request(r.participants(),r.debts(),r.options(),SEED,Duration.ofMillis(100),()->{
                if(ref[0].firstPlanNs==null)return false;
                if(!cancel)LockSupport.parkNanos(130_000_000L);
                return cancel;
            },true));
            var t=ref[0].execute();
            assertEquals(cancel?Stop.CANCELLED:Stop.TIME_LIMIT,t.stop());
            assertTrue(t.feasible());assertFalse(t.optimal());
        }
        var r=even(20,new Dp());
        Run[] ref=new Run[1];
        ref[0]=new Run(new Request(r.participants(),r.debts(),r.options(),SEED,Duration.ofSeconds(10),()->ref[0].masks>0,true));
        var t=ref[0].execute();
        assertEquals(Stop.CANCELLED,t.stop());assertFalse(t.optimal());assertFalse(t.feasible());
    }
}
