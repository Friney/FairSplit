package com.friney.settlement;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.friney.settlement.Settlement.*;
import static com.friney.settlement.Fixtures.*;

class HybridTest {
    private static HybridTrace trace(Result result) {
        assertTrue(result.validation().orElseThrow().isValid());
        return result.diagnostics().hybrid();
    }

    private static Request coprime(Options options, int r) {
        int[] values = new int[r];
        int d = r / 2;
        Arrays.fill(values, 0, d, d-r);
        Arrays.fill(values, d, r, d);
        return balances(options, values);
    }

    @Test void tableAndBudget() {
        var p95 = new Hybrid();
        assertEquals(1, p95.calibration().k());
        assertEquals(Duration.ofMillis(100), regression(p95).budget());
        assertEquals(p95.predictedNs(10), p95.predictedNs(4));
        assertTrue(p95.predictedNs(27).isEmpty());
        assertEquals(141_117_200, p95.predictedNs(25).orElseThrow());
        for (int ms : List.of(50,100,200)) {
            var in = coprime(p95,25);
            var r = solve(new Request(in.participants(),in.debts(),p95,SEED,
                    Duration.ofMillis(ms),()->false,true));
            var h = trace(r);
            assertEquals(25,h.residual());
            assertEquals(p95.predictedNs(25).orElseThrow(),h.predictedNs());
            assertEquals(h.predictedNs() <= h.remainingNs() ? Method.BNB : Method.SA,h.branch());
            assertTrue(r.count().getAsInt() <= h.candidates().get("GREEDY"));
            assertTrue(h.stagesNs().containsKey("assemble"));
            assertTrue(r.iterations()<=40_000);
            assertEquals(24,r.count().getAsInt());
        }
        assertEquals(Method.SA, HybridSearch.choose(p95.predictedNs(25),100_000_000,true));
    }

    @Test void directPairsAndScale() {
        var o = new Hybrid();
        for (var r : List.of(request(o),balances(o,-6,1,2,3),balances(o,-1,-2,-3,6))) {
            var a=solve(r);
            assertTrue(a.optimal());
            assertEquals("DIRECT",trace(a).source());
            assertNull(trace(a).branch());
        }
        var p = request(o,debt("x","y","1.00"),debt("a","c","3.0"),debt("b","d","1.0"));
        assertEquals("L0",trace(solve(p)).certificate());
        // Equal magnitudes from different IDs must not collapse.
        var input = request(o,debt("a","x","8.00"),debt("b","y","7"),
                debt("c","y","5"),debt("d","e","1"),debt("f","g","1.000"));
        var result=solve(input);
        assertEquals(3,trace(result).pairs());
        assertEquals(3,trace(result).residual());
        assertEquals(5,result.count().orElseThrow());
        assertTrue(result.optimal());
        assertEquals("DIRECT",trace(result).certificate());
        assertNull(trace(result).branch());
    }

    @Test void originalGreedyBeatsResidualAndReceivesCertificate() {
        var r=solve(balances(new Hybrid(),-8,-4,-11,-14,18,8,5,3,3));
        assertEquals(6,trace(r).candidates().get("GREEDY"));
        assertEquals(7,trace(r).candidates().get("PAIRS_GREEDY"));
        assertEquals("GREEDY",trace(r).source());
        assertEquals("L1",trace(r).certificate());
        assertEquals(6,r.count().getAsInt());
        assertTrue(r.optimal());
    }

    @Test void conditionalTriplesAndUnboundedScale() {
        var o = new Hybrid();
        var x = solve(balances(o,-4,-4,-4,2,5,5));
        assertEquals("ABSENT", trace(x).triples());
        assertEquals("L2", trace(x).certificate());
        assertEquals(5,trace(x).l2());
        var y = solve(balances(o,-9,-5,-2,10,6));
        assertEquals("NOT_NEEDED",trace(y).triples());
        assertEquals("L1",trace(y).certificate());
        var found = solve(balances(o,-9,-6,-2,8,5,4));
        assertEquals("FOUND",trace(found).triples());
        assertNull(trace(found).l2());
        assertEquals(Method.BNB,trace(found).branch());
        assertEquals(4,found.count().getAsInt());
        var big = solve(request(o,debt("A","D","8E30"),debt("A","E","1E30"),
                debt("B","E","4E30"),debt("B","F","2E30"),debt("C","F","2E30")));
        assertEquals("BNB_UNAVAILABLE",trace(big).decision());
        assertEquals(Method.SA,trace(big).branch());
        assertTrue(big.count().getAsInt()<=5);
    }

    @Test void originalPlanSurvivesInterruptions() {
        var req = regression(new Hybrid());
        for (boolean cancel : List.of(false,true)) {
            var ref=new AtomicReference<Run>();
            var run=new Run(new Request(req.participants(),req.debts(),req.options(),SEED,
                    Duration.ofMillis(100),()->{
                        if(ref.get().firstPlanNs==null)return false;
                        if(cancel)return true;
                        LockSupport.parkNanos(110_000_000);
                        return false;
                    },true));
            ref.set(run);
            var r=run.execute();
            assertEquals(cancel?Stop.CANCELLED:Stop.TIME_LIMIT,r.stop());
            assertEquals("GREEDY",trace(r).source());
            assertEquals(4,r.count().getAsInt());
            assertFalse(r.optimal());
        }
        var zero=solve(new Request(req.participants(),req.debts(),req.options(),1,
                Duration.ofNanos(1),()->false,true));
        assertEquals(Stop.TIME_LIMIT,zero.stop());
        assertFalse(zero.feasible());
    }

    @Test void saOutsideTableAndSeed() {
        var in=coprime(new Hybrid(),27);
        var req=new Request(in.participants(),in.debts(),in.options(),37,Duration.ofSeconds(5),()->false,true);
        var a=solve(req);
        assertEquals("OUT_OF_TABLE",trace(a).decision());
        assertEquals(Method.SA,trace(a).branch());
        assertEquals(40000,a.iterations());
        assertEquals(plan(a),plan(solve(req)));
        assertNull(trace(a).predictedNs());
    }

    @Test void interruptedCalibrationFallsBack() {
        Thread.currentThread().interrupt();
        try {
            var fallback = HybridForecast.measure();
            assertEquals(1, fallback.k());
            assertTrue(fallback.status().contains("Interrupted"));
            assertEquals(0, fallback.coverage());
        } finally {
            Thread.interrupted();
        }
    }

    @Test void calibrationIsShared() {
        var first = new Hybrid(true).calibration();
        assertSame(first, new Hybrid(true).calibration());
        assertTrue(first.k()>0 && Double.isFinite(first.k()));
        if (first.status().equals("OK")) {
            assertEquals(4,first.coverage());
            assertTrue(first.elapsedNs()<=2_000_000_000L);
        } else {
            assertTrue(first.status().startsWith("FALLBACK:"));
            assertEquals(1,first.k());
        }
        assertEquals(1,new Hybrid().calibration().k());
    }
}
