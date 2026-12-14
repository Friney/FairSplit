package com.friney.debtoptimizer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class ValidationResult {
    private final List<String> errors;
    ValidationResult(List<String> errors) { this.errors = Collections.unmodifiableList(new ArrayList<>(errors)); }
    public boolean isValid() { return errors.isEmpty(); }
    public List<String> getErrors() { return errors; }
}
