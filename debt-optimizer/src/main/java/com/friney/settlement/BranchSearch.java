package com.friney.settlement;

import com.friney.debtoptimizer.DebtOptimizer;
import com.friney.debtoptimizer.Transfer;
import java.util.*;
import static com.friney.settlement.Settlement.*;

/** Ветвь завершает целый нулевой блок, содержащий первый оставшийся ID. */
final class BranchSearch {
    private final Run run;
    private final Problem problem;
    private final long[] value, equivalentBefore;
    private final int lower;
    private int upper;
    private final List<Transfer> path = new ArrayList<>();
    private final Map<Key,Integer> cache = new HashMap<>();
    private final long maxBytes;

    private record Key(long[] amounts) {
        @Override public int hashCode() { return Arrays.hashCode(amounts); }
        @Override public boolean equals(Object other) {
            return other instanceof Key k && Arrays.equals(amounts, k.amounts);
        }
    }

    /** Только для подготовленного остатка Hybrid. */
    record Start(List<Transfer> plan, int lower, List<Problem.Account> accounts) {}

    private BranchSearch(Run run, Problem problem, Bnb options, int lower) {
        this.run = run;
        this.problem = problem;
        this.lower = lower;
        maxBytes = Units.available(options.memoryMB());
        run.estimatedBytes = 256L << 10;
        if (maxBytes < run.estimatedBytes)
            throw new Run.Halt(Stop.MEMORY_LIMIT, "BNB: недостаточно памяти даже без кеша");
        value = Units.balances(run, problem);
        equivalentBefore = new long[value.length];
        for (int i = 0; i < value.length; i++)
            for (int j = 0; j < i; j++) if (value[j] == value[i]) equivalentBefore[i] |= 1L << j;
    }

    static Stop solve(Run run, Problem problem, Bnb options, Start ready) {
        int k = problem.accounts().size();
        if (k > 62) throw new Run.Halt(Stop.MODEL_LIMIT, "BNB: k=" + k + ", максимум 62 для маски");
        int lower = ready == null ? problem.bounds().lower() : ready.lower();
        if (ready != null) {
            run.candidate(ready.plan());
            problem = new Problem(ready.accounts(), problem.debtors(), problem.creditors());
        }
        var search = new BranchSearch(run, problem, options, lower);
        run.begin();
        if (ready == null) {
            run.bnbGreedyCalls++;
            var initial = new DebtOptimizer().optimizeGreedy(run.request.participants(), run.request.debts(), run::check).getTransfers();
            run.candidate(initial);
            search.upper = initial.size();
        } else {
            search.upper = ready.plan().size();
        }
        if (search.upper > search.lower) {
            search.visit((1L << k) - 1, problem.debtors().size(), problem.creditors().size());
            run.check();
            run.certificate = Proof.TREE_EXHAUSTED;
        }
        return Stop.COMPLETED;
    }

    private boolean dominated(long remaining) {
        long[] canonical = new long[Long.bitCount(remaining)];
        int index = 0;
        for (long bits = remaining; bits != 0; bits &= bits - 1)
            canonical[index++] = value[Long.numberOfTrailingZeros(bits)];
        // Отрицательные и положительные остатки разделены знаком, нулей нет.
        Arrays.sort(canonical);
        var key = new Key(canonical);
        Integer old = cache.get(key);
        if (old != null && old <= path.size()) return true;
        long bytes = 320L + 8L * canonical.length;
        if (old != null) cache.put(key, path.size());
        else if (run.estimatedBytes + bytes <= maxBytes) {
            cache.put(key, path.size());
            run.cacheEntries++;
            run.estimatedBytes += bytes;
        }
        return false;
    }

    private void visit(long remaining, int d, int c) {
        run.check();
        run.nodes++;
        if (path.size() + Math.max(d, c) >= upper) { run.boundCuts++; return; }
        if (remaining == 0) {
            upper = path.size();
            run.candidate(List.copyOf(path));
            return;
        }
        if (dominated(remaining)) { run.cacheCuts++; return; }
        int pivot = Long.numberOfTrailingZeros(remaining);
        long amount = value[pivot];
        long others = remaining & (remaining - 1);
        // Пары рассматриваются до блоков большего размера.
        for (long bits = others; bits != 0; bits &= bits - 1) {
            int i = Long.numberOfTrailingZeros(bits);
            if (value[i] == -amount) {
                complete(remaining, (1L << pivot) | (1L << i), d - 1, c - 1);
                break;
            }
        }
        extend(remaining, 1L << pivot, others, amount, d - (amount < 0 ? 1 : 0), c - (amount > 0 ? 1 : 0));
    }

    private void extend(long remaining, long group, long candidates, long sum, int d, int c) {
        if ((++run.nodes & 511) == 0) run.check();
        // Ищем лишь неразложимые группы. Добавление вершины не уменьшает оценку.
        if (upper == lower || path.size() + Long.bitCount(group) - 1 + Math.max(d, c) >= upper) {
            run.boundCuts++;
            return;
        }
        if (sum == 0) {
            if (Long.bitCount(group) > 2) complete(remaining, group, d, c);
            return;
        }
        for (long bits = candidates; bits != 0 && upper > lower; bits &= bits - 1) {
            int i = Long.numberOfTrailingZeros(bits);
            long x = value[i];
            if ((equivalentBefore[i] & candidates) != 0) { run.symmetryCuts++; continue; }
            extend(remaining, group | (1L << i), bits & (bits - 1), Math.addExact(sum, x),
                d - (x < 0 ? 1 : 0), c - (x > 0 ? 1 : 0));
        }
    }

    private void complete(long remaining, long group, int d, int c) {
        var pay = new ArrayList<Problem.Account>();
        var get = new ArrayList<Problem.Account>();
        for (long bits = group; bits != 0; bits &= bits - 1) {
            int i = Long.numberOfTrailingZeros(bits);
            (value[i] < 0 ? pay : get).add(problem.accounts().get(i));
        }
        int before = path.size();
        path.addAll(Problem.settle(pay, get));
        visit(remaining ^ group, d, c);
        path.subList(before, path.size()).clear();
    }
}
