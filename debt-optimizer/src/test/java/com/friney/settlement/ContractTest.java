package com.friney.settlement;

import com.friney.debtoptimizer.*;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
import static com.friney.settlement.Settlement.*;
import static com.friney.settlement.Fixtures.*;

class ContractTest {
    @Test void validationAndSnapshot() {
        var people = new ArrayList<>(List.of(new Participant("a")));
        var debts = new ArrayList<OriginalDebt>();
        var req = new Request(people, debts, new Greedy(), 5);
        people.clear();
        debts.add(debt("a","b","1"));
        assertEquals(1, req.participants().size());
        assertTrue(req.debts().isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> req.participants().clear());
        assertThrows(IllegalArgumentException.class, () -> debt("a","b","0"));
        assertThrows(IllegalArgumentException.class, () -> debt("a","b","-0.1"));
        assertThrows(NullPointerException.class, () -> new OriginalDebt("a","b",null));
        assertThrows(IllegalArgumentException.class, () -> new Participant(" "));
        for (var method : METHODS) {
            assertThrows(IllegalArgumentException.class, () -> solve(new Request(
                    List.of(new Participant("a"), new Participant("a")), List.of(), method, SEED)));
            assertThrows(IllegalArgumentException.class, () -> solve(new Request(
                    req.participants(), debts, method, SEED)));
            var bad = new OriginalDebt("a","b",new BigDecimal(java.math.BigInteger.ONE,Integer.MIN_VALUE));
            assertEquals(Stop.NUMERIC_LIMIT, solve(request(method,bad)).stop());
        }
        assertThrows(IllegalArgumentException.class, () -> new Ga(0));
        assertThrows(IllegalArgumentException.class, () -> new Sa(Double.NaN,.9,1,1));
        assertThrows(IllegalArgumentException.class, () -> new Sa(1,1,1,1));
        assertThrows(IllegalArgumentException.class, () -> new Sa(1,.9,0,1));
        assertThrows(IllegalArgumentException.class, () -> new Sa(1,.9,1,-1));
        assertThrows(IllegalArgumentException.class, () -> new Exact(0,1));
        assertThrows(IllegalArgumentException.class, () -> new Exact(1,0));
        assertThrows(IllegalArgumentException.class, () -> new Request(List.of(),List.of(),new Ga(),0,
                Duration.ZERO, () -> false,false));
    }

    @Test void limitsAreIndependentOfFeasibility() {
        for (var method : METHODS) {
            var r = regression(method);
            for (boolean cancel : List.of(true,false)) {
                var result = solve(new Request(r.participants(), r.debts(), method, SEED,
                        cancel ? Duration.ofSeconds(30) : Duration.ofNanos(1), () -> cancel, true));
                assertEquals(cancel ? Stop.CANCELLED : Stop.TIME_LIMIT,result.stop());
                assertTrue(result.plan().isEmpty());
                assertFalse(result.optimal());
                assertTrue(result.count().isEmpty());
            }
        }
        AtomicInteger checks = new AtomicInteger();
        var r = regression(new Sa());
        var partial = solve(new Request(r.participants(),r.debts(),r.options(),SEED,
                Duration.ofSeconds(30), () -> checks.incrementAndGet() > 40,true));
        assertEquals(Stop.CANCELLED,partial.stop());
        assertTrue(partial.validation().orElseThrow().isValid());
        assertTrue(partial.iterations() > 0 && partial.iterations() < 10000);
    }

    @Test void deterministicIndependentCallsAndHistory() throws Exception {
        assertEquals(Method.values().length,catalog().size());
        for (Options o : METHODS) {
            var base = regression(o);
            var req = new Request(base.participants(),base.debts(),o,SEED,Duration.ofMinutes(1),()->false,true);
            Result a = solve(req);
            assertTrue(a.feasible(),a::toString);
            assertTrue(a.totalNanos() >= a.searchNanos());
            assertFalse(a.history().isEmpty());
            int last = Integer.MAX_VALUE;
            long at = 0;
            for (var event : a.history()) {
                assertTrue(event.elapsedNanos() >= at && event.elapsedNanos() <= a.totalNanos());
                assertTrue(event.transfers() < last);
                at = event.elapsedNanos();
                last = event.transfers();
            }
            if (o instanceof Ga || o instanceof Sa) {
                try (var executor = Executors.newFixedThreadPool(2)) {
                    var first = executor.submit(() -> solve(req));
                    var second = executor.submit(() -> solve(req));
                    for (var future : List.of(first,second)) {
                        var replay = future.get();
                        assertEquals(plan(a),plan(replay));
                        assertEquals(a.iterations(),replay.iterations());
                        assertEquals(a.history().stream().map(Improvement::transfers).toList(),
                                replay.history().stream().map(Improvement::transfers).toList());
                    }
                }
            }
        }
    }
}
