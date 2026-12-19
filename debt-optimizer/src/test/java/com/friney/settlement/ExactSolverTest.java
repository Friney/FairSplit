package com.friney.settlement;

import com.google.ortools.sat.*;
import java.time.Duration;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.friney.settlement.Settlement.*;
import static com.friney.settlement.Fixtures.*;

class ExactSolverTest {
    public static class WithoutSolver {
        public static String probe() {
            var exact = solve(regression(new Exact()));
            return catalog().get(Method.EXACT).available() + ":" + exact.stop() + ":"
                    + exact.feasible() + ":" + solve(regression(new Greedy())).count().orElseThrow();
        }
    }

    @Test void bindingAbsentDoesNotSubstituteGreedy() throws Exception {
        var urls = new java.net.URL[]{
                Settlement.class.getProtectionDomain().getCodeSource().getLocation(),
                com.friney.debtoptimizer.Participant.class.getProtectionDomain().getCodeSource().getLocation(),
                getClass().getProtectionDomain().getCodeSource().getLocation()};
        try (var loader = new java.net.URLClassLoader(urls, ClassLoader.getPlatformClassLoader())) {
            var probe = loader.loadClass(WithoutSolver.class.getName()).getMethod("probe");
            assertEquals("false:UNAVAILABLE:false:4", probe.invoke(null));
        }
    }

    private ExactSolver.Model model() {
        assertTrue(ExactSolver.availability().available());
        var run = new Run(regression(new Exact()));
        return ExactSolver.build(run, Problem.prepare(run));
    }

    @Test void binaryActivationAndConservation() {
        var m = model();
        assertEquals(3, m.x().length);
        assertEquals(2, m.x()[0].length);
        assertEquals(6, m.y().length);
        var solver = new CpSolver();
        solver.getParameters().setNumWorkers(1);
        assertEquals(CpSolverStatus.OPTIMAL, solver.solve(m.cp()));
        assertEquals(3,solver.objectiveValue());
        assertEquals(8,solver.value(m.x()[0][1]));
        assertEquals(7,solver.value(m.x()[1][0]));
        assertEquals(5,solver.value(m.x()[2][0]));
        for (int i=0; i<6; i++) assertEquals(solver.value(m.x()[i/2][i%2]) > 0,solver.booleanValue(m.y()[i]));
        var phantom = model();
        phantom.cp().addEquality(phantom.x()[0][0],0);
        phantom.cp().addEquality(phantom.y()[0],1);
        assertEquals(CpSolverStatus.INFEASIBLE,solver.solve(phantom.cp()));
        var free = model();
        free.cp().addEquality(free.x()[0][1],8);
        free.cp().addEquality(free.y()[1],0);
        assertEquals(CpSolverStatus.INFEASIBLE,solver.solve(free.cp()));
        var wrongTotal = model();
        wrongTotal.cp().addEquality(LinearExpr.sum(wrongTotal.x()[0]),7);
        assertEquals(CpSolverStatus.INFEASIBLE,solver.solve(wrongTotal.cp()));
    }

    @Test void exactScalingAndResourceGuards() {
        for (String amount : List.of("0.000000000000000001","9007199254740991","1.2300000000000000000000")) {
            var result = OracleTest.checked(request(new Exact(),debt("a","b",amount)));
            assertEquals(1,result.count().orElseThrow());
        }
        for (String amount : List.of("1E-19","9007199254740992","1E40")) {
            var result = solve(request(new Exact(),debt("a","b",amount)));
            assertEquals(Stop.NUMERIC_LIMIT,result.stop());
            assertTrue(result.plan().isEmpty());
        }
        var tooLarge = solve(regression(new Exact(5,1)));
        assertEquals(Stop.MODEL_LIMIT,tooLarge.stop());
        assertTrue(tooLarge.solver().isEmpty());
        assertFalse(tooLarge.feasible());
        assertEquals(Proof.SOLVER_OPTIMAL,solve(regression(new Exact(6,2))).proof());
    }

    @Test void solverStatuses() {
        assertEquals(Stop.TIME_LIMIT,ExactSolver.termination(CpSolverStatus.FEASIBLE,null));
        assertEquals(Stop.TIME_LIMIT,ExactSolver.termination(CpSolverStatus.UNKNOWN,null));
        assertEquals(Stop.CANCELLED,ExactSolver.termination(CpSolverStatus.FEASIBLE,Stop.CANCELLED));
        assertEquals(Stop.SOLVER_ERROR,ExactSolver.termination(CpSolverStatus.MODEL_INVALID,null));
        assertEquals(Stop.SOLVER_ERROR,ExactSolver.termination(CpSolverStatus.INFEASIBLE,null));
        assertEquals(Stop.COMPLETED,ExactSolver.termination(CpSolverStatus.OPTIMAL,null));
    }

    private Request couplets(Options method) {
        // Haglin & Ford §3.3.2, binary powers. Construct one feasible source via a hub.
        int[] net = new int[28];
        for (int i=0; i<6; i++) net[i] = -(1 << i);
        net[6] = -63;
        for (int i=7; i<=18; i++) net[i] = -(1 << i);
        for (int i=0; i<3; i++) net[19+i] = 3 << (2*i);
        for (int i=0; i<6; i++) net[22+i] = (3 << (7+2*i)) + (1 << i);
        return balances(method,net);
    }

    @Test void cancelInsideNativeSearch() {
        var r = couplets(new Exact());
        Thread caller = Thread.currentThread();
        // Only the polling thread can request cancellation, not the preparation code.
        var result = solve(new Request(r.participants(),r.debts(),r.options(),SEED,Duration.ofSeconds(10),
                () -> Thread.currentThread() != caller,false));
        assertEquals(Stop.CANCELLED,result.stop());
        assertTrue(result.solver().isPresent());
        if (result.feasible()) assertTrue(result.validation().orElseThrow().isValid());
        else assertTrue(result.count().isEmpty());
    }

    @Test void publishedCoupletsExample() {
        for (Options method : List.of(new Greedy(),new Exact())) {
            var r = couplets(method);
            var result = solve(new Request(r.participants(),r.debts(),method,SEED,Duration.ofSeconds(5),()->false,true));
            System.out.println("Haglin-Ford " + method.method() + " " + result.stop() + " " + result.count()
                    + " " + result.proof() + " " + result.solver());
            if (method instanceof Greedy) assertTrue(result.feasible());
            else {
                assertTrue(result.feasible() || result.stop() == Stop.TIME_LIMIT);
                if (result.stop() == Stop.TIME_LIMIT && result.feasible() && !result.optimal()) {
                    var info = result.solver().orElseThrow();
                    assertEquals("FEASIBLE", info.status());
                    assertEquals(result.count().orElseThrow() - info.bound().orElseThrow(),
                            info.absoluteGap().orElseThrow());
                }
            }
            if (result.feasible()) assertTrue(result.validation().orElseThrow().isValid());
            if (result.feasible()) assertTrue(result.count().orElseThrow() >= 21);
            if (result.optimal() || method instanceof Greedy) assertEquals(21,result.count().orElseThrow());
        }
    }
}
