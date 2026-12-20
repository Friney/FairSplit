package com.friney.settlement;

import com.friney.debtoptimizer.*;
import java.util.*;
import static com.friney.settlement.Settlement.*;

final class Run {
    static final class Halt extends RuntimeException {
        final Stop reason;
        Halt(Stop reason, String message) { super(message); this.reason = reason; }
    }

    private final long start = System.nanoTime();
    final Request request;
    final Random random;
    private final long budget;
    private final List<Improvement> history = new ArrayList<>();
    private List<Transfer> candidate;
    private long searchStart;
    private boolean searching;
    private Bounds bounds;
    int iterations;
    long masks, transitions, nodes, boundCuts, symmetryCuts, cacheCuts, estimatedBytes;
    int cacheEntries;
    Long firstPlanNs;
    Proof certificate = Proof.NONE;

    private Diagnostics diagnostics() {
        if (request.method() != Method.DP && request.method() != Method.BNB) return null;
        return new Diagnostics(masks, transitions, nodes, boundCuts, symmetryCuts, cacheCuts,
                cacheEntries, estimatedBytes, firstPlanNs);
    }
    SolverInfo solver;
    String detail = "";

    Run(Request request) {
        this.request = request;
        budget = request.budget().toNanos();
        random = new Random(request.seed());
    }

    long elapsed() { return System.nanoTime() - start; }
    long remaining() { return budget - elapsed(); }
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
        if (firstPlanNs == null && (request.method() == Method.DP || request.method() == Method.BNB)) firstPlanNs = elapsed();
        candidate = plan;
        improvement(plan.size());
    }

    Result execute() {
        Stop stop;
        try {
            check();
            Problem p = Problem.prepare(this);
            bounds = p.bounds();
            check();
            if (p.accounts().isEmpty()) {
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
                    case Bnb bnb -> BranchSearch.solve(this, p, bnb);
                    case Dp dp -> MaskSearch.solve(this, p, dp);
                    case Ga ga -> GeneticSearch.solve(this, p, ga);
                    case Sa sa -> AnnealingSearch.solve(this, p, sa);
                };
            }
        } catch (Halt h) {
            stop = h.reason;
            detail = h.getMessage();
        }
        long search = searching ? elapsed() - searchStart : 0;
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
        if (stop == Stop.COMPLETED || stop == Stop.ITERATIONS) {
            Stop limit = limit();
            if (limit != null) stop = limit;
        }
        return new Result(request.method(), Optional.ofNullable(candidate), Optional.ofNullable(validation),
                proof, stop, elapsed(), search, iterations, Optional.ofNullable(bounds),
                Optional.ofNullable(solver), detail, history, diagnostics());
    }
}
