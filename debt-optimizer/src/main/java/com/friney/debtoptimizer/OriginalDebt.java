package com.friney.debtoptimizer;

import java.math.BigDecimal;
import java.util.Objects;

public final class OriginalDebt {
    private final String debtorId;
    private final String creditorId;
    private final BigDecimal amount;

    public OriginalDebt(String debtorId, String creditorId, BigDecimal amount) {
        this.debtorId = requireId(debtorId); this.creditorId = requireId(creditorId);
        this.amount = Objects.requireNonNull(amount, "amount");
        if (amount.signum() <= 0) throw new IllegalArgumentException("Debt amount must be positive");
    }
    private static String requireId(String id) { if (id == null || id.trim().isEmpty()) throw new IllegalArgumentException("Participant id must not be blank"); return id; }
    public String getDebtorId() { return debtorId; }
    public String getCreditorId() { return creditorId; }
    public BigDecimal getAmount() { return amount; }
}
