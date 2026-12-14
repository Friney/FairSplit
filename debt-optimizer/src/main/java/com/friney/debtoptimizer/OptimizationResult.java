package com.friney.debtoptimizer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class OptimizationResult {
    private final List<Transfer> transfers;
    OptimizationResult(List<Transfer> transfers) { this.transfers = Collections.unmodifiableList(new ArrayList<>(transfers)); }
    public List<Transfer> getTransfers() { return transfers; }
}
