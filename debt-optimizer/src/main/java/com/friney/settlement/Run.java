package com.friney.settlement;

import com.friney.debtoptimizer.*;
import java.util.*;
import java.util.function.LongSupplier;
import static com.friney.settlement.Settlement.*;

final class Run {
    static final class Halt extends RuntimeException {
        final Stop reason;
        Halt(Stop reason, String message) { super(message); this.reason = reason; }
    }

    private final LongSupplier clock;
    private final long start;
    final long searchBudget;
    boolean searchTimedOut;
    final Request request;
    final Random random;
    private final long budget;
    private final List<Improvement> history = new ArrayList<>();
    private List<Transfer> candidate;
    private long searchStart;
    private boolean searching;
    private Bounds bounds;
    int iterations;
    int bnbGreedyCalls;
    long masks, transitions, nodes, boundCuts, symmetryCuts, cacheCuts, estimatedBytes;
    int cacheEntries;
    Long firstPlanNs;
    Proof certificate = Proof.NONE;
    private final HybridSearch hybrid;

    private Diagnostics diagnostics(long total) {
        if (hybrid == null && request.method() != Method.DP && request.method() != Method.BNB) return null;
        return new Diagnostics(masks, transitions, nodes, boundCuts, symmetryCuts, cacheCuts,
                cacheEntries, estimatedBytes, firstPlanNs, hybrid == null ? null : hybrid.trace(total > budget));
    }
    SolverInfo solver;
    String detail = "";

    Run(Request request) {
        this(request, System::nanoTime, System.nanoTime());
    }

    Run(Request request, LongSupplier clock, long start) {
        this(request, clock, start, null);
    }

    Run(Request request, Run parent) {
        this(request, parent.clock, parent.clock.getAsLong(), parent);
    }

    private Run(Request request, LongSupplier clock, long start, Run parent) {
        this.clock = clock;
        this.start = start;
        this.request = request;
        budget = parent == null ? request.budget().toNanos() : parent.searchBudget - (start - parent.start);
        searchBudget = request.options() instanceof Hybrid ? budget - budget / 20 : budget;
        random = new Random(request.seed());
        hybrid = request.options() instanceof Hybrid options ? new HybridSearch(this, options) : null;
    }

    long elapsed() { return clock.getAsLong() - start; }
    long remaining() { return searchBudget - elapsed(); }
    Stop limit() {
        if (Thread.currentThread().isInterrupted() || request.cancelled().getAsBoolean()) return Stop.CANCELLED;
        return remaining() <= 0 ? Stop.TIME_LIMIT : null;
    }
    void check() {
        Stop stop = limit();
        if (stop != null) throw new Halt(stop, stop.name());
    }
    void begin() {
        check();
        searchStart = elapsed();
        searching = true;
    }
    synchronized void improvement(int count) {
        if (request.history() && (history.isEmpty() || history.getLast().transfers() > count))
            history.add(new Improvement(elapsed(), count));
    }
    void candidate(List<Transfer> plan) {
        if (firstPlanNs == null && (hybrid != null || request.method() == Method.DP || request.method() == Method.BNB)) firstPlanNs = elapsed();
        candidate = plan;
        improvement(plan.size());
    }

    void strengthen(int lower) {
        if (lower > bounds.lower()) bounds = new Bounds(lower, bounds.upper());
    }

    void includeHistory(Run child, int fixed) {
        for (var event : child.history) {
            int count = fixed + event.transfers();
            if (history.isEmpty() || count < history.getLast().transfers())
                history.add(new Improvement(child.start - start + event.elapsedNanos(), count));
        }
    }

    Result execute() { return execute(null); }

    Result execute(BranchSearch.Start initial) {
        Stop stop;
        try {
            check();
            Problem p = Problem.prepare(this);
            bounds = p.bounds();
            if (initial != null) strengthen(initial.lower());
            check();
            if (p.accounts().isEmpty() && hybrid == null) {
                candidate(List.of());
                stop = Stop.COMPLETED;
            } else {
                stop = switch (request.options()) {
                    case Greedy ignored -> {
                        begin();
                        candidate(new DebtOptimizer().optimizeGreedy(request.participants(),
                                request.debts(), this::check).getTransfers());
                        yield Stop.COMPLETED;
                    }
                    case Exact exact -> {
                        long pairs = (long) p.debtors().size() * p.creditors().size();
                        if (pairs > exact.maxPairs()) throw new Halt(Stop.MODEL_LIMIT, "Pairs: " + pairs);
                        Availability availability = exactAvailability();
                        if (!availability.available()) throw new Halt(Stop.UNAVAILABLE, availability.detail());
                        yield ExactSolver.solve(this, p, exact);
                    }
                    case Bnb bnb -> BranchSearch.solve(this, p, bnb, initial);
                    case Dp dp -> MaskSearch.solve(this, p, dp);
                    case Ga ga -> GeneticSearch.solve(this, p, ga);
                    case Sa sa -> AnnealingSearch.solve(this, p, sa);
                    case Hybrid ignored -> hybrid.solve(p);
                };
            }
        } catch (Halt h) {
            stop = h.reason;
            detail = h.getMessage();
        }
        long search = searching ? elapsed() - searchStart : 0;
        if (hybrid != null) {
            searchTimedOut = stop == Stop.TIME_LIMIT;
            hybrid.finishStage();
        }
        ValidationResult validation = null;
        Proof proof = Proof.NONE;
        if (candidate != null) {
            validation = DebtValidator.validate(request.participants(), request.debts(), candidate);
            if (!validation.isValid()) {
                stop = Stop.INVALID_PLAN;
                candidate = null;
            } else if (solver != null && solver.status().equals("OPTIMAL")) {
                proof = Proof.SOLVER_OPTIMAL;
            } else if (candidate.size() == bounds.lower()) {
                proof = Proof.LOWER_BOUND;
            } else {
                proof = certificate;
            }
        }
        if (hybrid != null) hybrid.validated(proof);
        boolean finished = stop == Stop.COMPLETED || stop == Stop.ITERATIONS;
        if (finished && (Thread.currentThread().isInterrupted() || request.cancelled().getAsBoolean()))
            stop = Stop.CANCELLED;
        long total = elapsed();
        if (finished && stop != Stop.CANCELLED && total >= budget) stop = Stop.TIME_LIMIT;
        return new Result(request.method(), Optional.ofNullable(candidate), Optional.ofNullable(validation),
                proof, stop, total, search, iterations, Optional.ofNullable(bounds),
                Optional.ofNullable(solver), detail, history, diagnostics(total));
    }
}
