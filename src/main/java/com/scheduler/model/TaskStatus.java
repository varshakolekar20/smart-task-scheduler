package com.scheduler.model;

/**
 * Lifecycle state of a task during a scheduler run.
 */
public enum TaskStatus {
    PENDING,
    RUNNING,
    COMPLETED,
    FAILED,
    SKIPPED
}
