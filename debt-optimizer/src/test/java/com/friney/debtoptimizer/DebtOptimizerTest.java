package com.friney.debtoptimizer;

import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class DebtOptimizerTest {
    private final DebtOptimizer optimizer = new DebtOptimizer();
    private Participant p(String id) { return new Participant(id); }
    private OriginalDebt d(String from, String to, String amount) { return new OriginalDebt(from, to, new BigDecimal(amount)); }
    private List<Participant> people(String... ids) { List<Participant> result = new ArrayList<>(); for (String id : ids) result.add(p(id)); return result; }
    private void valid(List<Participant> people, List<OriginalDebt> debts) {
        OptimizationResult result = optimizer.optimizeGreedy(people, debts);
        ValidationResult validation = optimizer.validate(people, debts, result);
        assertTrue(validation.isValid(), validation.getErrors().toString());
    }

    @Test void twoParticipantsAndMultipleDebtorsCreditors() {
        valid(people("a", "b"), Arrays.asList(d("a", "b", "12")));
        valid(people("a", "b", "c", "d"), Arrays.asList(d("a", "c", "8"), d("b", "c", "3"), d("b", "d", "5")));
    }
    @Test void netsMutualAndCyclicDebts() {
        List<Participant> people = people("a", "b", "c");
        valid(people, Arrays.asList(d("a", "b", "10"), d("b", "a", "4")));
        OptimizationResult cycle = optimizer.optimizeGreedy(people, Arrays.asList(d("a", "b", "10"), d("b", "c", "10"), d("c", "a", "10")));
        assertTrue(cycle.getTransfers().isEmpty());
        valid(people, Arrays.asList(d("a", "b", "10"), d("b", "c", "10"), d("c", "a", "10")));
    }
    @Test void combinesDuplicateEdgesAndHandlesZeroAndEmpty() {
        valid(people("a", "b"), Arrays.asList(d("a", "b", "1"), d("a", "b", "2")));
        assertTrue(optimizer.optimizeGreedy(people("a", "b"), Collections.emptyList()).getTransfers().isEmpty());
        assertTrue(optimizer.optimizeGreedy(Collections.emptyList(), Collections.emptyList()).getTransfers().isEmpty());
    }
    @Test void preservesPreciseDecimalsAndValidatesIndependently() {
        List<Participant> people = people("a", "b", "c");
        List<OriginalDebt> debts = Arrays.asList(d("a", "b", "0.10"), d("b", "c", "0.03"));
        valid(people, debts);
        OptimizationResult result = optimizer.optimizeGreedy(people, debts);
        assertEquals(0, new BigDecimal("0.07").compareTo(result.getTransfers().get(0).getAmount()));
        assertEquals(0, new BigDecimal("0.03").compareTo(result.getTransfers().get(1).getAmount()));
        ValidationResult invalid = DebtValidator.validate(people, debts, Arrays.asList(new Transfer("a", "a", BigDecimal.ONE)));
        assertFalse(invalid.isValid());
    }
    @Test void rejectsUnbalancedParticipantSetAndUnknownIds() {
        assertThrows(IllegalArgumentException.class, () -> optimizer.optimizeGreedy(people("a", "b"), Arrays.asList(d("a", "missing", "1"))));
    }
}
