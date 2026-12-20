package com.friney.settlement;

import com.friney.debtoptimizer.*;
import java.time.Duration;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Серверная точка входа. Каждый вызов имеет собственный бюджет и генератор. */
public final class Settlement {
    private Settlement() {}

    public enum Method { GREEDY, EXACT, GA, SA, BNB, DP }
    public enum Stop { COMPLETED, ITERATIONS, TIME_LIMIT, CANCELLED, MODEL_LIMIT,
        NUMERIC_LIMIT, UNAVAILABLE, SOLVER_ERROR, INVALID_PLAN, MEMORY_LIMIT }
    public enum Proof { NONE, LOWER_BOUND, SOLVER_OPTIMAL, TREE_EXHAUSTED, DP_COMPLETE }
    public record Availability(boolean available, String detail) {}

    public static Map<Method, Availability> catalog() {
        var result = new EnumMap<Method, Availability>(Method.class);
        for (Method m : Method.values()) result.put(m, new Availability(true, "Java"));
        result.put(Method.EXACT, exactAvailability());
        return Collections.unmodifiableMap(result);
    }

    // Keep the other methods usable even if the Java binding itself is missing.
    static Availability exactAvailability() {
        try {
            return ExactSolver.availability();
        } catch (LinkageError e) {
            return new Availability(false, e.toString());
        }
    }

    public sealed interface Options permits Greedy, Exact, Ga, Sa, Bnb, Dp {
        Method method();
    }
    public record Bnb(int memoryMB) implements Options {
        public Bnb() { this(256); }
        public Bnb { if (memoryMB < 1) throw new IllegalArgumentException("Positive memory budget required"); }
        public Method method() { return Method.BNB; }
    }
    public record Dp(int memoryMB) implements Options {
        public Dp() { this(256); }
        public Dp { if (memoryMB < 1) throw new IllegalArgumentException("Positive memory budget required"); }
        public Method method() { return Method.DP; }
    }
    public record Diagnostics(long masks, long transitions, long nodes, long boundCuts, long symmetryCuts,
                              long cacheCuts, int cacheEntries, long estimatedBytes, Long firstPlanNs) {}
    public record Greedy() implements Options {
        public Method method() { return Method.GREEDY; }
    }
    public record Exact(int maxPairs, int workers) implements Options {
        public Exact() { this(10_000, 1); }
        public Exact {
            if (maxPairs < 1 || maxPairs > 100_000 || workers < 1 || workers > 64)
                throw new IllegalArgumentException("Invalid model or worker limit");
        }
        public Method method() { return Method.EXACT; }
    }
    public record Ga(int generations) implements Options {
        public Ga() { this(100); }
        public Ga {
            if (generations < 1) throw new IllegalArgumentException("Positive generations required");
        }
        public Method method() { return Method.GA; }
    }
    public record Sa(double initialTemperature, double cooling, int interval, int iterations) implements Options {
        public Sa() { this(1.0, 0.95, 100, 10_000); }
        public Sa {
            if (!(initialTemperature > 0 && Double.isFinite(initialTemperature))
                    || !(cooling > 0 && cooling < 1) || interval < 1 || iterations < 1)
                throw new IllegalArgumentException("Invalid annealing schedule");
        }
        public Method method() { return Method.SA; }
    }

    public record Request(List<Participant> participants, List<OriginalDebt> debts, Options options,
                          long seed, Duration budget, BooleanSupplier cancelled, boolean history) {
        public Request {
            participants = List.copyOf(participants);
            debts = List.copyOf(debts);
            Objects.requireNonNull(options);
            Objects.requireNonNull(cancelled);
            if (budget.isNegative() || budget.isZero() || budget.compareTo(Duration.ofDays(365)) > 0)
                throw new IllegalArgumentException("Budget must be in (0, 365 days]");
        }
        public Method method() { return options.method(); }
        public Request(List<Participant> people, List<OriginalDebt> debts, Options options, long seed) {
            this(people, debts, options, seed, Duration.ofMinutes(1), () -> false, false);
        }
    }

    public record Bounds(int lower, int upper) {}
    public record Improvement(long elapsedNanos, int transfers) {}
    public record SolverInfo(String status, OptionalDouble bound, OptionalDouble absoluteGap) {}
    public record Result(Method method, Optional<List<Transfer>> plan, Optional<ValidationResult> validation,
                         Proof proof, Stop stop, long totalNanos, long searchNanos, int iterations,
                         Optional<Bounds> bounds, Optional<SolverInfo> solver, String detail,
                         List<Improvement> history, Diagnostics diagnostics) {
        public Result(Method method, Optional<List<Transfer>> plan, Optional<ValidationResult> validation,
                      Proof proof, Stop stop, long totalNanos, long searchNanos, int iterations,
                      Optional<Bounds> bounds, Optional<SolverInfo> solver, String detail,
                      List<Improvement> history) {
            this(method, plan, validation, proof, stop, totalNanos, searchNanos, iterations,
                    bounds, solver, detail, history, null);
        }
        public Result {
            plan = plan.map(List::copyOf);
            history = List.copyOf(history);
        }
        public boolean feasible() { return plan.isPresent(); }
        public boolean optimal() { return proof != Proof.NONE; }
        public OptionalInt count() {
            return plan.isPresent() ? OptionalInt.of(plan.get().size()) : OptionalInt.empty();
        }
    }

    public static Result solve(Request request) {
        return new Run(request).execute();
    }
}
