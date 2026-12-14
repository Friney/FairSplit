package com.friney.debtoptimizer;

import java.math.BigDecimal;
import java.util.Objects;

public final class Transfer {
    private final String fromId;
    private final String toId;
    private final BigDecimal amount;
    public Transfer(String fromId, String toId, BigDecimal amount) {
        this.fromId = Objects.requireNonNull(fromId, "fromId"); this.toId = Objects.requireNonNull(toId, "toId");
        this.amount = Objects.requireNonNull(amount, "amount");
    }
    public String getFromId() { return fromId; }
    public String getToId() { return toId; }
    public BigDecimal getAmount() { return amount; }
}
