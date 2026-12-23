package com.friney.settlement;

import com.friney.debtoptimizer.*;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.*;

import static com.friney.settlement.Settlement.*;

/** Состояние одного запроса. Для каждой оценки учитывается полный план. */
final class HybridSearch {
    private final Run run;
    private final Hybrid options;
    private final List<Transfer> fixed = new ArrayList<>();
    private final Map<String,Integer> counts = new LinkedHashMap<>();
    private final Map<String,Long> times = new LinkedHashMap<>();
    private int active, residual, best = Integer.MAX_VALUE;
    private Integer l0, l1, l2;
    private String source = "NONE", certificate = "NONE", triples = "NOT_NEEDED";
    private Method branch;
    private Long predicted, remaining;
    private String decision = "NO_SEARCH", stage = "balances";
    private long since;
    private int multiplicity, sortThreshold;
    private boolean absSorted;
    private Integer bnbLower, bnbInitialSize;
    private Stop childStop;

    // Рабочая эвристика опыта 6.2, применяется только при входе в BNB из Hybrid.
    static int repeatThreshold(int largerSide) { return Math.max(3, largerSide / 2); }

    record Order(List<Problem.Account> accounts, int multiplicity, int threshold, boolean sorted) {}

    static Order order(Problem p) {
        int size = Math.max(p.debtors().size(), p.creditors().size());
        int threshold = repeatThreshold(size);
        int max = 0;
        for (var side : List.of(p.debtors(), p.creditors())) {
            if (side.size() != size) continue;
            var frequencies = new HashMap<BigDecimal,Integer>();
            for (var a : side)
                max = Math.max(max, frequencies.merge(a.balance().stripTrailingZeros(), 1, Integer::sum));
        }
        if (max < threshold) return new Order(p.accounts(), max, threshold, false);
        var sorted = p.accounts().stream().sorted(Comparator
                .comparing((Problem.Account a) -> a.balance().abs(), Comparator.reverseOrder())
                .thenComparing(Problem.Account::id)).toList();
        return new Order(sorted, max, threshold, true);
    }

    HybridSearch(Run run, Hybrid options) {
        this.run = run;
        this.options = options;
    }

    private void stage(String next) {
        long t = run.elapsed();
        times.put(stage, t - since);
        stage = next;
        since = t;
    }

    void finishStage() { stage("validation"); }
    void validated(Proof proof) {
        stage("end");
        if (proof == Proof.NONE) certificate = "NONE";
        else if (certificate.equals("NONE")) certificate = "L0";
    }

    HybridTrace trace(boolean overBudget) {
        return new HybridTrace("P95", options.calibration(), active, residual, fixed.size(),
                l0, l1, l2, triples, predicted, remaining, branch, decision, counts, source, certificate, times,
                multiplicity, sortThreshold, absSorted, bnbLower, bnbInitialSize,
                run.searchBudget, childStop, run.searchTimedOut, overBudget);
    }

    private void consider(String name, List<Transfer> plan) {
        int count = fixed.size() + plan.size();
        counts.put(name, count);
        if (count >= best) return;
        var full = new ArrayList<Transfer>(count);
        full.addAll(fixed);
        full.addAll(plan);
        run.candidate(full);
        best = count;
        source = name;
    }

    private boolean direct(Problem p) {
        if (p.debtors().size() > 1 && p.creditors().size() > 1) return false;
        stage("direct");
        consider("DIRECT", Problem.settle(p.debtors(), p.creditors()));
        certificate = "DIRECT";
        run.strengthen(best);
        return true;
    }

    private Problem removePairs(Problem p) {
        Map<BigDecimal,Deque<String>> creditors = new HashMap<>();
        var accounts = new ArrayList<>(p.accounts());
        accounts.sort(Comparator.comparing(Problem.Account::id));
        for (var a : accounts) {
            run.check();
            if (a.balance().signum() > 0)
                creditors.computeIfAbsent(a.balance().stripTrailingZeros(), x -> new ArrayDeque<>()).add(a.id());
        }
        Set<String> used = new HashSet<>();
        for (var a : accounts) {
            run.check();
            if (a.balance().signum() > 0) continue;
            var amount = a.balance().negate();
            var matches = creditors.get(amount.stripTrailingZeros());
            if (matches == null || matches.isEmpty()) continue;
            String id = matches.removeFirst();
            fixed.add(new Transfer(a.id(), id, amount));
            used.add(a.id());
            used.add(id);
            residual -= 2;
        }
        if (used.isEmpty()) return p;
        // Сохраняем исходный порядок оставшихся участников, в том числе для SA.
        return new Problem(p.accounts().stream().filter(a -> !used.contains(a.id())).toList(),
                p.debtors().stream().filter(a -> !used.contains(a.id())).toList(),
                p.creditors().stream().filter(a -> !used.contains(a.id())).toList());
    }

    private boolean hasTriple(Problem p) {
        // Два разных ID одной стороны и один ID противоположного знака.
        Set<BigDecimal> values = new HashSet<>();
        for (var a : p.accounts()) values.add(a.balance().stripTrailingZeros());
        for (var side : List.of(p.debtors(), p.creditors())) {
            for (int i = 1; i < side.size(); i++) {
                for (int j = 0; j < i; j++) {
                    if ((j & 63) == 0) run.check();
                    var required = side.get(i).balance().add(side.get(j).balance()).negate();
                    if (values.contains(required.stripTrailingZeros())) return true;
                }
            }
        }
        run.check();
        return false;
    }

    private boolean certified() {
        if (best == l0) certificate = "L0";
        else if (l1 != null && best == l1) certificate = "L1";
        else if (l2 != null && best == l2) certificate = "L2";
        else return false;
        return true;
    }

    private boolean available(Problem p) {
        if (residual > 62 || Units.available(256) < (256L << 10)) return false;
        try {
            Units.balances(run, p);
            return true;
        } catch (Run.Halt h) {
            if (h.reason != Stop.NUMERIC_LIMIT) throw h;
            return false;
        }
    }

    static Method choose(OptionalLong prediction, long left, boolean available) {
        return available && prediction.isPresent() && prediction.getAsLong() <= left ? Method.BNB : Method.SA;
    }

    Stop solve(Problem original) {
        active = residual = original.accounts().size();
        l0 = original.bounds().lower();
        run.begin();
        if (direct(original)) return Stop.COMPLETED;
        var people = run.request.participants();
        var debts = run.request.debts();
        var greedy = new DebtOptimizer();
        stage("greedy");
        var ready = greedy.optimizeGreedy(people, debts, run::check).getTransfers();
        consider("GREEDY", ready);
        if (certified()) return Stop.COMPLETED;

        stage("pairs");
        var p = removePairs(original);
        if (direct(p)) return Stop.COMPLETED;
        if (!fixed.isEmpty()) {
            stage("materialize");
            people = p.accounts().stream().map(a -> new Participant(a.id())).toList();
            debts = Problem.settle(p.debtors(), p.creditors()).stream()
                    .map(t -> new OriginalDebt(t.getFromId(), t.getToId(), t.getAmount())).toList();
            stage("residualGreedy");
            ready = greedy.optimizeGreedy(people, debts, run::check).getTransfers();
            consider("PAIRS_GREEDY", ready);
        }

        stage("bounds");
        l1 = Math.max(l0, fixed.size() + residual - residual / 3);
        run.strengthen(l1);
        if (certified()) return Stop.COMPLETED;
        int possible = Math.max(l1, fixed.size() + residual - residual / 4);
        if (possible >= best) {
            stage("triples");
            triples = "UNKNOWN";
            if (hasTriple(p)) triples = "FOUND";
            else {
                triples = "ABSENT";
                l2 = possible;
                run.strengthen(l2);
                if (certified()) return Stop.COMPLETED;
            }
        }
        stage("forecast");
        run.check();
        var estimate = options.predictedNs(residual);
        if (estimate.isPresent()) predicted = estimate.getAsLong();
        boolean eligible = estimate.isPresent() && available(p);
        run.check();
        remaining = run.remaining();
        if (remaining <= 0) return Stop.TIME_LIMIT;
        branch = choose(estimate, remaining, eligible);
        decision = estimate.isEmpty() ? "OUT_OF_TABLE" : !eligible ? "BNB_UNAVAILABLE"
                : branch == Method.BNB ? "FITS" : "INSUFFICIENT_TIME";
        Options target = branch == Method.BNB ? new Bnb() : new Sa(1, .95, 100, 40_000);
        BranchSearch.Start initial = null;
        if (branch == Method.BNB) {
            stage("bnbOrder");
            run.check();
            var order = order(p);
            multiplicity = order.multiplicity();
            sortThreshold = order.threshold();
            absSorted = order.sorted();
            bnbLower = (l2 == null ? l1 : l2) - fixed.size();
            bnbInitialSize = ready.size();
            initial = new BranchSearch.Start(ready, bnbLower, order.accounts());
        }
        stage("branch");
        run.check();
        long left = run.remaining();
        if (left <= 0) return Stop.TIME_LIMIT;
        var request = new Request(people, debts, target, run.request.seed(), Duration.ofNanos(left),
                run.request.cancelled(), run.request.history());
        var child = new Run(request, run);
        Result result = child.execute(initial);
        run.bnbGreedyCalls = child.bnbGreedyCalls;
        childStop = result.stop();
        stage("assemble");
        run.includeHistory(child, fixed.size());
        run.iterations = result.iterations();
        if (result.diagnostics() != null) {
            var d = result.diagnostics();
            run.nodes = d.nodes();
            run.boundCuts = d.boundCuts();
            run.symmetryCuts = d.symmetryCuts();
            run.cacheCuts = d.cacheCuts();
            run.cacheEntries = d.cacheEntries();
            run.estimatedBytes = d.estimatedBytes();
        }
        result.plan().ifPresent(plan -> consider(branch.name(), plan));
        if (result.optimal() && fixed.size() + result.count().orElseThrow() == best) {
            run.certificate = result.proof();
            certificate = branch + "_" + result.proof();
        } else certified();
        run.detail = result.detail();
        return result.stop();
    }
}
