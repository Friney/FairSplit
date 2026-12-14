package com.friney.debtoptimizer;

import java.util.Objects;

public final class Participant {
    private final String id;

    public Participant(String id) {
        if (id == null || id.trim().isEmpty()) throw new IllegalArgumentException("Participant id must not be blank");
        this.id = id;
    }

    public String getId() { return id; }
    @Override public boolean equals(Object other) { return other instanceof Participant && id.equals(((Participant) other).id); }
    @Override public int hashCode() { return Objects.hash(id); }
    @Override public String toString() { return id; }
}
