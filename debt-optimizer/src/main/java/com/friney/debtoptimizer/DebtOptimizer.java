package com.friney.debtoptimizer;

import java.math.BigDecimal;
import java.util.*;

/** Public entry point for debt settlement algorithms. */
public final class DebtOptimizer {
    public OptimizationResult optimizeGreedy(Collection<Participant> participants, Collection<OriginalDebt> debts) {
        return optimizeGreedy(participants, debts, () -> {});
    }

    /** The checkpoint may abort the calculation by throwing a runtime exception. */
    public OptimizationResult optimizeGreedy(Collection<Participant> participants, Collection<OriginalDebt> debts,
                                             Runnable checkpoint) {
        Map<String, BigDecimal> balances = new HashMap<>();
        for (Participant participant : participants) {
            checkpoint.run();
            if (balances.put(participant.getId(), BigDecimal.ZERO) != null) throw new IllegalArgumentException("Duplicate participant: " + participant.getId());
        }
        for (OriginalDebt debt : debts) {
            checkpoint.run();
            if (!balances.containsKey(debt.getDebtorId()) || !balances.containsKey(debt.getCreditorId())) throw new IllegalArgumentException("Debt references an unknown participant");
            balances.put(debt.getDebtorId(), balances.get(debt.getDebtorId()).subtract(debt.getAmount()));
            balances.put(debt.getCreditorId(), balances.get(debt.getCreditorId()).add(debt.getAmount()));
        }
        BigDecimal total = balances.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        if (total.signum() != 0) throw new IllegalArgumentException("Source obligations do not balance to zero");
        Comparator<Map.Entry<String, BigDecimal>> order = Comparator.<Map.Entry<String, BigDecimal>, BigDecimal>comparing(e -> e.getValue().abs()).reversed().thenComparing(Map.Entry::getKey);
        PriorityQueue<Map.Entry<String, BigDecimal>> debtors = new PriorityQueue<>(order);
        PriorityQueue<Map.Entry<String, BigDecimal>> creditors = new PriorityQueue<>(order);
        for (Map.Entry<String, BigDecimal> entry : balances.entrySet()) {
            checkpoint.run();
            if (entry.getValue().signum() < 0) debtors.add(new AbstractMap.SimpleImmutableEntry<>(entry.getKey(), entry.getValue().abs()));
            else if (entry.getValue().signum() > 0) creditors.add(new AbstractMap.SimpleImmutableEntry<>(entry.getKey(), entry.getValue()));
        }
        List<Transfer> result = new ArrayList<>();
        while (!debtors.isEmpty() && !creditors.isEmpty()) {
            checkpoint.run();
            Map.Entry<String, BigDecimal> debtor = debtors.remove();
            Map.Entry<String, BigDecimal> creditor = creditors.remove();
            BigDecimal amount = debtor.getValue().min(creditor.getValue());
            result.add(new Transfer(debtor.getKey(), creditor.getKey(), amount));
            BigDecimal debtLeft = debtor.getValue().subtract(amount), creditLeft = creditor.getValue().subtract(amount);
            if (debtLeft.signum() > 0) debtors.add(new AbstractMap.SimpleImmutableEntry<>(debtor.getKey(), debtLeft));
            if (creditLeft.signum() > 0) creditors.add(new AbstractMap.SimpleImmutableEntry<>(creditor.getKey(), creditLeft));
        }
        return new OptimizationResult(result);
    }

    public ValidationResult validate(Collection<Participant> participants, Collection<OriginalDebt> debts, OptimizationResult result) {
        return DebtValidator.validate(participants, debts, result.getTransfers());
    }
}
