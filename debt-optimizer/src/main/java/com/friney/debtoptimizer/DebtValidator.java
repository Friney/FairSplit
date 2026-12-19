package com.friney.debtoptimizer;

import java.math.BigDecimal;
import java.util.*;

/** Independently recomputes participant balances from the supplied source and result data. */
public final class DebtValidator {
    private DebtValidator() { }

    public static ValidationResult validate(Collection<Participant> participants, Collection<OriginalDebt> debts, Collection<Transfer> transfers) {
        List<String> errors = new ArrayList<>();
        Map<String, BigDecimal> before = zeroBalances(participants, errors);
        Map<String, BigDecimal> transferBalances = zeroBalances(participants, errors);
        for (OriginalDebt debt : debts) {
            if (!before.containsKey(debt.getDebtorId()) || !before.containsKey(debt.getCreditorId())) { errors.add("Source debt references an unknown participant"); continue; }
            before.put(debt.getDebtorId(), before.get(debt.getDebtorId()).subtract(debt.getAmount()));
            before.put(debt.getCreditorId(), before.get(debt.getCreditorId()).add(debt.getAmount()));
        }
        BigDecimal netTotal = BigDecimal.ZERO;
        for (BigDecimal balance : before.values()) netTotal = netTotal.add(balance);
        if (netTotal.signum() != 0) errors.add("Source obligations do not balance to zero");
        Map<String, Set<String>> directions = new HashMap<>();
        for (Transfer transfer : transfers) {
            if (transfer.getFromId().equals(transfer.getToId())) errors.add("Transfer is addressed to the same participant");
            if (transfer.getAmount().signum() <= 0) errors.add("Transfer amount must be positive");
            if (!transferBalances.containsKey(transfer.getFromId()) || !transferBalances.containsKey(transfer.getToId())) { errors.add("Transfer references an unknown participant"); continue; }
            if (before.get(transfer.getFromId()).signum() >= 0 || before.get(transfer.getToId()).signum() <= 0)
                errors.add("Transfer must go from a net debtor to a net creditor");
            if (!directions.computeIfAbsent(transfer.getFromId(), key -> new HashSet<>()).add(transfer.getToId()))
                errors.add("Duplicate transfer direction must be merged");
            transferBalances.put(transfer.getFromId(), transferBalances.get(transfer.getFromId()).subtract(transfer.getAmount()));
            transferBalances.put(transfer.getToId(), transferBalances.get(transfer.getToId()).add(transfer.getAmount()));
        }
        if (!before.keySet().equals(transferBalances.keySet())) errors.add("Participant sets differ");
        BigDecimal sourceNetObligations = BigDecimal.ZERO;
        for (BigDecimal balance : before.values()) if (balance.signum() < 0) sourceNetObligations = sourceNetObligations.add(balance.abs());
        BigDecimal transferred = BigDecimal.ZERO;
        for (Transfer transfer : transfers) transferred = transferred.add(transfer.getAmount());
        if (sourceNetObligations.compareTo(transferred) != 0) errors.add("Total net obligations differ from total transfers");
        for (String id : before.keySet()) {
            if (before.get(id).compareTo(transferBalances.get(id)) != 0) errors.add("Balance changed for participant " + id);
            BigDecimal settledBalance = before.get(id).subtract(transferBalances.get(id));
            if (settledBalance.signum() != 0) errors.add("Unsettled balance for participant " + id);
        }
        return new ValidationResult(errors);
    }

    private static Map<String, BigDecimal> zeroBalances(Collection<Participant> participants, List<String> errors) {
        Map<String, BigDecimal> balances = new HashMap<>();
        for (Participant participant : participants) if (balances.put(participant.getId(), BigDecimal.ZERO) != null) errors.add("Duplicate participant " + participant.getId());
        return balances;
    }
}
