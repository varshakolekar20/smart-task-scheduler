package com.scheduler.model;

import java.util.List;
import java.util.Objects;

/**
 * Immutable definition of a schedulable unit of work and its prerequisite task IDs.
 */
public record Task(
    String id,
    String name,
    Priority priority,
    long estimatedMillis,
    int maxRetries,
    List<String> dependencies,
    Runnable action
) {
    public Task {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Task id cannot be null or blank");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Task name cannot be null or blank");
        }
        Objects.requireNonNull(priority, "Priority cannot be null");
        if (estimatedMillis < 0) {
            throw new IllegalArgumentException("estimatedMillis cannot be negative: " + estimatedMillis);
        }
        if (maxRetries < 0) {
            throw new IllegalArgumentException("maxRetries cannot be negative: " + maxRetries);
        }
        id = id.trim();
        name = name.trim();
        dependencies = dependencies == null
            ? List.of()
            : dependencies.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .distinct()
                .toList();
        action = action != null ? action : () -> {};
    }

    public Task(
        String id,
        String name,
        Priority priority,
        long estimatedMillis,
        int maxRetries,
        List<String> dependencies
    ) {
        this(id, name, priority, estimatedMillis, maxRetries, dependencies, () -> {});
    }

    public Task withAction(Runnable customAction) {
        return new Task(id, name, priority, estimatedMillis, maxRetries, dependencies, customAction);
    }
}
