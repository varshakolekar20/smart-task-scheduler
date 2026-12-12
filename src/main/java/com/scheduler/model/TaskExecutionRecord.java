package com.scheduler.model;

/**
 * Outcome details for a single task execution attempt sequence.
 */
public record TaskExecutionRecord(
    String taskId,
    String taskName,
    Priority priority,
    TaskStatus status,
    int attempts,
    long durationMillis,
    int waveIndex,
    String message
) {
}
