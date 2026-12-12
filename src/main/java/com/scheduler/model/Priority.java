package com.scheduler.model;

import java.util.Locale;

/**
 * Execution priority for scheduled tasks; higher weights execute first when ready.
 */
public enum Priority {
    LOW(1),
    MEDIUM(2),
    HIGH(3),
    CRITICAL(4);

    private final int weight;

    Priority(int weight) {
        this.weight = weight;
    }

    public int weight() {
        return weight;
    }

    public static Priority fromString(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Priority cannot be blank");
        }
        try {
            return Priority.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(
                "Unknown priority '" + raw + "'. Expected one of: LOW, MEDIUM, HIGH, CRITICAL"
            );
        }
    }
}
