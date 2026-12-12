package com.scheduler.model;

import java.util.List;

/**
 * Thrown when a task dependency graph contains a circular dependency.
 */
public class CycleDetectedException extends RuntimeException {
    private final List<String> cyclePath;

    public CycleDetectedException(List<String> cyclePath) {
        super("Circular dependency detected: " + String.join(" -> ", cyclePath));
        this.cyclePath = List.copyOf(cyclePath);
    }

    public List<String> getCyclePath() {
        return cyclePath;
    }
}
