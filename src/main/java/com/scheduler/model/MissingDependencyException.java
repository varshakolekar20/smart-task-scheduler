package com.scheduler.model;

/**
 * Thrown when a task declares a dependency on an unknown task ID.
 */
public class MissingDependencyException extends RuntimeException {
    private final String taskId;
    private final String missingDependencyId;

    public MissingDependencyException(String taskId, String missingDependencyId) {
        super("Task '" + taskId + "' depends on unknown task '" + missingDependencyId + "'");
        this.taskId = taskId;
        this.missingDependencyId = missingDependencyId;
    }

    public String getTaskId() {
        return taskId;
    }

    public String getMissingDependencyId() {
        return missingDependencyId;
    }
}
