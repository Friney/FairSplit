package com.friney.settlement;

import com.friney.debtoptimizer.Transfer;
import com.google.ortools.Loader;
import com.google.ortools.sat.*;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import static com.friney.settlement.Settlement.*;

final class ExactSolver {
    static final long MAX_UNITS = (1L << 53) - 1;

    static Availability availability() {
        try {
            Loader.loadNativeLibraries();
            return new Availability(true, "OR-Tools CP-SAT 9.9.3963");
        } catch (LinkageError | RuntimeException e) {
            return new Availability(false, e.toString());
        }
    }

    static Stop solve(Run run, Problem p, Exact options) {
        try {
            Model model = build(run, p);
            return search(run, p, model, options);
        } catch (LinkageError e) {
            throw new Run.Halt(Stop.UNAVAILABLE, e.toString());
        } catch (ArithmeticException e) {
            throw new Run.Halt(Stop.NUMERIC_LIMIT, "Integer scaling overflow");
        } catch (Run.Halt h) {
            throw h;
        } catch (RuntimeException e) {
            throw new Run.Halt(Stop.SOLVER_ERROR, e.toString());
        }
    }

    record Model(CpModel cp, IntVar[][] x, BoolVar[] y, int scale) {}

    static Model build(Run run, Problem p) {
        int d = p.debtors().size(), c = p.creditors().size();
        int scale = 0;
        for (var a : p.accounts()) {
            run.check();
            scale = Math.max(scale, a.balance().stripTrailingZeros().scale());
        }
        if (scale > 18) throw new Run.Halt(Stop.NUMERIC_LIMIT, "More than 18 fractional digits");
        long[] supply = units(p.debtors(), scale), demand = units(p.creditors(), scale);
        // CP-SAT also checks the sum of all variable domains. Check before allocating the grid.
        long domains = (long) d * c;
        for (long s : supply) {
            run.check();
            for (long t : demand) domains = Math.addExact(domains, Math.min(s, t));
        }
        if (domains > Long.MAX_VALUE / 4)
            throw new Run.Halt(Stop.NUMERIC_LIMIT, "Aggregate domain too large");

        CpModel cp = new CpModel();
        IntVar[][] x = new IntVar[d][c];
        BoolVar[] y = new BoolVar[d * c];
        for (int i = 0; i < d; i++) {
            for (int j = 0; j < c; j++) {
                run.check();
                long cap = Math.min(supply[i], demand[j]);
                IntVar amount = x[i][j] = cp.newIntVar(0, cap, "");
                BoolVar used = y[i * c + j] = cp.newBoolVar("");
                cp.addLessOrEqual(used, amount);
                cp.addLessOrEqual(amount, LinearExpr.term(used, cap));
            }
            cp.addEquality(LinearExpr.sum(x[i]), supply[i]);
        }
        IntVar[] column = new IntVar[d];
        for (int j = 0; j < c; j++) {
            run.check();
            for (int i = 0; i < d; i++) column[i] = x[i][j];
            cp.addEquality(LinearExpr.sum(column), demand[j]);
        }
        cp.minimize(LinearExpr.sum(y));
        String issue = cp.validate();
        if (!issue.isEmpty()) throw new Run.Halt(Stop.SOLVER_ERROR, issue);
        return new Model(cp, x, y, scale);
    }

    private static long[] units(List<Problem.Account> side, int scale) {
        long[] values = new long[side.size()];
        long total = 0;
        for (int i = 0; i < side.size(); i++) {
            values[i] = side.get(i).balance().abs().movePointRight(scale).longValueExact();
            total = Math.addExact(total, values[i]);
            if (total > MAX_UNITS) throw new Run.Halt(Stop.NUMERIC_LIMIT, "Scaled total exceeds 2^53-1");
        }
        return values;
    }

    private static Stop search(Run run, Problem p, Model m, Exact options) {
        var solver = new CpSolver();
        var params = solver.getParameters().setNumWorkers(options.workers())
                .setRandomSeed(Long.hashCode(run.request.seed()))
                .setAbsoluteGapLimit(0).setRelativeGapLimit(0);
        CpSolverSolutionCallback callback = run.request.history() ? new CpSolverSolutionCallback() {
            @Override public void onSolutionCallback() {
                run.improvement((int) objectiveValue());
            }
        } : null;
        Thread owner = Thread.currentThread();
        var interrupted = new AtomicReference<Stop>();
        // A callback alone cannot stop a search before its first feasible solution.
        Thread watcher = Thread.ofVirtual().unstarted(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                Stop reason = owner.isInterrupted() ? Stop.CANCELLED : run.limit();
                if (reason != null) {
                    interrupted.compareAndSet(null, reason);
                    solver.stopSearch();
                }
                LockSupport.parkNanos(2_000_000L);
            }
        });
        CpSolverStatus status;
        run.begin();
        watcher.start();
        try {
            run.check();
            params.setMaxTimeInSeconds(Math.max(1L, run.remaining()) / 1e9);
            status = solver.solve(m.cp, callback);
        } finally {
            watcher.interrupt();
            try {
                watcher.join();
            } catch (InterruptedException ex) {
                owner.interrupt();
            }
        }
        boolean feasible = status == CpSolverStatus.OPTIMAL || status == CpSolverStatus.FEASIBLE;
        double bound = solver.bestObjectiveBound();
        boolean hasBound = Double.isFinite(bound) && (feasible || status == CpSolverStatus.UNKNOWN);
        run.solver = new SolverInfo(status.name(), hasBound ? OptionalDouble.of(bound) : OptionalDouble.empty(),
                feasible && hasBound ? OptionalDouble.of(Math.max(0, solver.objectiveValue() - bound))
                        : OptionalDouble.empty());
        if (feasible) {
            var plan = new ArrayList<Transfer>();
            int index = 0;
            for (int i = 0; i < m.x.length; i++) {
                for (int j = 0; j < m.x[i].length; j++) {
                    long amount = solver.value(m.x[i][j]);
                    if (solver.booleanValue(m.y[index++]) != (amount > 0) || amount < 0)
                        throw new Run.Halt(Stop.INVALID_PLAN, "Activation mismatch");
                    if (amount > 0) plan.add(new Transfer(p.debtors().get(i).id(),
                            p.creditors().get(j).id(), BigDecimal.valueOf(amount, m.scale)));
                }
            }
            if (solver.objectiveValue() != plan.size())
                throw new Run.Halt(Stop.INVALID_PLAN, "Objective mismatch");
            run.candidate(plan);
        }
        run.detail = solver.getSolutionInfo();
        return termination(status, interrupted.get());
    }

    static Stop termination(CpSolverStatus status, Stop interrupted) {
        return switch (status) {
            case OPTIMAL -> Stop.COMPLETED;
            case FEASIBLE, UNKNOWN -> interrupted == null ? Stop.TIME_LIMIT : interrupted;
            default -> Stop.SOLVER_ERROR;
        };
    }
}
