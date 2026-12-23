package com.friney.settlement;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.friney.settlement.Fixtures.*;
import static com.friney.settlement.Settlement.*;

class HybridBranchTest {
    private static Problem problem(String... balances) {
        var a = new ArrayList<Problem.Account>();
        for (String value : balances)
            a.add(new Problem.Account("id" + a.size(),new BigDecimal(value)));
        return new Problem(List.copyOf(a),a.stream().filter(x->x.balance().signum()<0).toList(),
                a.stream().filter(x->x.balance().signum()>0).toList());
    }

    @Test void orderIsLocalAndSignSensitive() {
        assertEquals(3,HybridSearch.repeatThreshold(7));
        assertEquals(4,HybridSearch.repeatThreshold(8));
        assertEquals(4,HybridSearch.repeatThreshold(9));
        var p = problem("-2","-2.0","-3","-4","-5","-6","-7","-2.00","11","20");
        var below = HybridSearch.order(p);
        assertEquals(3,below.multiplicity());
        assertSame(p.accounts(),below.accounts());
        for (String last : List.of("-7","-2.000")) {
            var a = problem("-2.00","-2","-2.0","-2","-5","-6",last,"-4","11",
                    last.equals("-7")?"19":"14");
            var o = HybridSearch.order(a);
            assertTrue(o.sorted());
            assertEquals(4,o.threshold());
            assertEquals("id9",o.accounts().getFirst().id());
            assertEquals("id0",a.accounts().getFirst().id());
            assertEquals(List.of("id0","id1","id2","id3"),o.accounts().stream()
                    .filter(x->x.balance().intValue()==-2).limit(4).map(Problem.Account::id).toList());
        }
        assertTrue(HybridSearch.order(problem("-1","-2","-6","3","3.0","3.00")).sorted());
        assertFalse(HybridSearch.order(problem("-1","-1","-2","1","1","2")).sorted());
        assertFalse(HybridSearch.order(problem("-5","-5","-5","1","2","3","9")).sorted());
    }

    @Test void residualBoundAndPlan() {
        for (var v : List.of(new int[]{-8,-7,-4,11,5,3},new int[]{-8,-7,-4,11,5,3,-20,20})) {
            int p=(v.length-6)/2;
            var run=new Run(balances(new Hybrid(),v));
            var a=run.execute();
            var h=a.diagnostics().hybrid();
            assertEquals(Method.BNB,h.branch());
            assertEquals(p,h.pairs());
            assertEquals(5,h.bnbInitialSize());
            assertEquals(4,h.bnbLower());
            assertEquals(4+p,h.l1());
            assertEquals(4+p,a.count().orElseThrow());
            assertEquals(Proof.LOWER_BOUND,a.proof());
            assertEquals(0,run.bnbGreedyCalls);
            assertEquals(solve(balances(new Dp(),v)).count(),a.count());
            var standalone=new Run(balances(new Bnb(),v));
            assertEquals(Proof.TREE_EXHAUSTED,standalone.execute().proof());
            assertEquals(1,standalone.bnbGreedyCalls);
        }
    }

    @Test void originalInsuranceIsNotTheResidualIncumbent() {
        int[] v={-8,8,-5,-15,-2,-4,10,19,12,20,-35};
        var a=solve(balances(new Hybrid(),v));
        var h=a.diagnostics().hybrid();
        assertEquals(1,h.pairs());
        assertEquals(8,h.candidates().get("GREEDY"));
        assertEquals(9,h.candidates().get("PAIRS_GREEDY"));
        assertEquals(8,h.bnbInitialSize());
        assertEquals(6,h.bnbLower());
        assertEquals("GREEDY",h.source());
        assertEquals(Proof.TREE_EXHAUSTED,a.proof());
        assertEquals(solve(balances(new Dp(),v)).count(),a.count());
    }

    @Test void sortedSearchRetainsZeroIntermediaryAndMatchesDp() {
        int[] v={0,-7,-7,-7,-7,-7,5,5,5,5,5,5,5};
        var input=balances(new Hybrid(),v);
        var original=List.copyOf(input.participants());
        var a=solve(input);
        assertTrue(a.diagnostics().hybrid().absSorted());
        assertEquals(7,a.diagnostics().hybrid().multiplicity());
        assertEquals(original,input.participants());
        assertTrue(a.optimal());
        assertEquals(solve(balances(new Dp(),v)).count(),a.count());
    }

    @Test void internalL2AndTimedOutIncumbent() {
        int[] v={-4,-4,-4,2,5,5};
        var q=balances(new Bnb(),v);
        var p=Problem.prepare(new Run(q));
        var plan=solve(balances(new Greedy(),v)).plan().orElseThrow();
        var result=new Run(q).execute(new BranchSearch.Start(plan,5,p.accounts()));
        assertEquals(Proof.LOWER_BOUND,result.proof());
        assertEquals(0,result.diagnostics().nodes());
        assertEquals(solve(balances(new Dp(),v)).count(),result.count());
        var ref=new AtomicReference<Run>();
        var child=new Run(q,()->ref.get().firstPlanNs==null?0L:q.budget().toNanos(),0);
        ref.set(child);
        var timed=child.execute(new BranchSearch.Start(plan,4,p.accounts()));
        assertEquals(Stop.TIME_LIMIT,timed.stop());
        assertEquals(Proof.NONE,timed.proof());
        assertEquals(plan,timed.plan().orElseThrow());
        assertTrue(timed.validation().orElseThrow().isValid());
    }

    @Test void commonClockAndNoSecondReserve() {
        var input=balances(new Hybrid(),-8,-7,-4,11,5,3);
        for(int ms : List.of(50,100,200)) {
            long t=ms*1_000_000L, end=t-t/20;
            var clock=new AtomicLong(3_000_000);
            var q=new Request(input.participants(),input.debts(),input.options(),SEED,Duration.ofMillis(ms),()->false,true);
            var parent=new Run(q,clock::get,0);
            var h=parent.execute().diagnostics().hybrid();
            assertEquals(end,h.searchBudgetNs());
            assertEquals(end-3_000_000,h.remainingNs());
            clock.addAndGet(500_000);
            var child=new Run(balances(new Bnb(),-8,-7,-4,11,5,3),parent);
            assertEquals(end-3_500_000,child.remaining());
            clock.set(end);
            assertEquals(Stop.TIME_LIMIT,child.limit());
            assertEquals(Stop.TIME_LIMIT,parent.limit());
            for(long now : new long[]{end,t+1}) {
                var ref=new AtomicReference<Run>();
                var run=new Run(q,()->ref.get().firstPlanNs==null?0L:now,0);
                ref.set(run);
                var a=run.execute();
                assertEquals(Stop.TIME_LIMIT,a.stop());
                assertTrue(a.feasible());
                var trace=a.diagnostics().hybrid();
                assertTrue(trace.searchTimedOut());
                assertEquals(now>t,trace.overBudget());
                assertNull(trace.branch());
            }
        }
    }
}
