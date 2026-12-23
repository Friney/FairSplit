package com.friney.settlement;

import com.friney.debtoptimizer.*;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.friney.settlement.Settlement.*;
import static com.friney.settlement.Fixtures.*;

class OracleTest {
    // Enumerate unlabelled set partitions by opening at most one new block per participant.
    static int optimum(Request request) {
        Map<String, BigDecimal> net = new TreeMap<>();
        for (OriginalDebt debt : request.debts()) {
            net.merge(debt.getCreditorId(), debt.getAmount(), BigDecimal::add);
            net.merge(debt.getDebtorId(), debt.getAmount().negate(), BigDecimal::add);
        }
        var values = net.values().stream().filter(v -> v.signum() != 0).toList();
        assertTrue(values.size() <= 8);
        BigDecimal[] sums = new BigDecimal[values.size()];
        Arrays.fill(sums, BigDecimal.ZERO);
        return values.size() - groups(values, 0, sums, 0);
    }

    private static int groups(List<BigDecimal> v, int pos, BigDecimal[] sums, int used) {
        if (pos == v.size()) {
            for (int i = 0; i < used; i++) if (sums[i].signum() != 0) return -1;
            return used;
        }
        int best = -1;
        for (int i = 0; i <= used; i++) {
            BigDecimal previous = sums[i];
            sums[i] = previous.add(v.get(pos));
            best = Math.max(best, groups(v, pos + 1, sums, Math.max(used, i + 1)));
            sums[i] = previous;
        }
        return best;
    }

    static Result checked(Request request) {
        int optimum = optimum(request);
        Result r = solve(request);
        assertTrue(r.feasible(), r::toString);
        assertTrue(r.validation().orElseThrow().isValid());
        int count = r.count().orElseThrow();
        Bounds bounds = r.bounds().orElseThrow();
        assertTrue(bounds.lower() <= optimum && optimum <= count && count <= bounds.upper());
        if (r.optimal()) assertEquals(optimum, count);
        if (count == bounds.lower()) assertTrue(r.optimal());
        if (request.method() == Method.EXACT && optimum > 0) {
            assertEquals(Proof.SOLVER_OPTIMAL, r.proof());
            assertEquals("OPTIMAL", r.solver().orElseThrow().status());
            assertEquals(0.0, r.solver().get().absoluteGap().orElseThrow());
        }
        return r;
    }

    @Test void generatedInstances() {
        Random random = new Random(SEED);
        int proven = 0, bnb = 0, dp = 0;
        for (int test = 0; test < 112; test++) {
            int[] a = new int[2 + test % 7];
            do {
                a[0] = 0;
                for (int i = 1; i < a.length; i++) {
                    a[i] = (random.nextBoolean() ? 1 : -1) * (1 + random.nextInt(10));
                    a[0] -= a[i];
                }
            } while (a[0] == 0);
            var hybrid = checked(balances(new Hybrid(), a));
            assertTrue(hybrid.optimal());
            assertTrue(hybrid.count().orElseThrow() <= solve(balances(new Greedy(), a)).count().orElseThrow());
            for (Options method : METHODS) {
                Result r = checked(balances(method, a));
                if (r.proof() == Proof.SOLVER_OPTIMAL) proven++;
                if (method instanceof Bnb && r.optimal()) bnb++;
                if (method instanceof Dp && r.optimal()) dp++;
            }
        }
        System.out.println("seed=" + SEED + " ILP proven=" + proven + " skipped=" + (112 - proven));
        System.out.println("BNB proven=" + bnb + " DP proven=" + dp);
        assertEquals(112, bnb);
        assertEquals(112, dp);
        assertEquals(112, proven);
    }

    @Test void fairSplitCounterexampleAndDefaultSettings() {
        Result greedy = checked(regression(new Greedy()));
        assertEquals(List.of("A>D=8", "B>E=7", "C>D=4", "C>E=1"), plan(greedy));
        assertFalse(greedy.optimal());
        assertEquals(new Bounds(3,4), greedy.bounds().orElseThrow());
        assertEquals(3, checked(regression(new Exact())).count().orElseThrow());
        assertEquals(100, checked(regression(new Ga())).iterations());
        assertEquals(10000, checked(regression(new Sa())).iterations());
    }

    @Test void publishedCashFlowExample() {
        for (Options method : METHODS) {
            var r = checked(request(method, debt("0","2","50"), debt("1","3","30"), debt("2","3","10")));
            if (method instanceof Greedy) assertEquals(List.of("0>2=40","1>3=30","0>3=10"), plan(r));
            assertEquals(3, r.count().orElseThrow());
        }
    }

    @Test void edgeCasesAndInvariants() {
        for (Options method : METHODS) {
            for (var input : List.of(request(method), request(method, debt("a","a","3")),
                    request(method, debt("a","b","4"),debt("b","a","4")))) {
                Result empty = checked(input);
                assertTrue(empty.plan().orElseThrow().isEmpty());
                assertEquals(new Bounds(0,0), empty.bounds().orElseThrow());
            }
            checked(balances(method, -1,-2,-3,6));
            checked(balances(method, -6,1,2,3));
            checked(balances(method, -5,-5,5,5));
            checked(request(method, debt("a","b","0.0001"),debt("a","b","0.0002"),debt("b","a","0.0001")));
            var base = regression(method);
            var cycle = new ArrayList<>(base.debts());
            cycle.addAll(List.of(debt("A","B","0.123"), debt("B","C","0.123"), debt("C","A","0.123")));
            var scaled = base.debts().stream().map(d -> new OriginalDebt(d.getDebtorId(),d.getCreditorId(),
                    d.getAmount().multiply(new BigDecimal("0.037")))).toList();
            int count = checked(base).count().orElseThrow();
            for (var changed : List.of(cycle,scaled)) {
                var next = new Request(base.participants(), changed, method, SEED);
                assertEquals(optimum(base), optimum(next));
                assertEquals(count, checked(next).count().orElseThrow());
            }
        }
    }
}
