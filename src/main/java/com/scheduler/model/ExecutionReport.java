package com.scheduler.model;

import java.util.List;

/**
 * Complete planning and execution summary returned by the scheduler.
 */
public record ExecutionReport(
    List<String> plannedOrder,
    List<List<String>> parallelWaves,
    List<String> criticalPath,
    long criticalPathMillis,
    List<TaskExecutionRecord> records,
    long totalElapsedMillis
) {
    public long countByStatus(TaskStatus status) {
        return records.stream().filter(r -> r.status() == status).count();
    }

    public String formatSummary() {
        StringBuilder sb = new StringBuilder();
        sb.append("=== Execution Plan ===\n");
        sb.append("Order         : ").append(String.join(" -> ", plannedOrder)).append('\n');
        sb.append("Parallel Waves: ").append(parallelWaves.size()).append('\n');
        for (int i = 0; i < parallelWaves.size(); i++) {
            sb.append("  Wave ").append(i + 1).append(": ").append(parallelWaves.get(i)).append('\n');
        }
        sb.append("Critical Path : ").append(String.join(" -> ", criticalPath))
          .append(" (").append(criticalPathMillis).append(" ms est.)\n");

        if (!records.isEmpty()) {
            sb.append("\n=== Execution Results ===\n");
            for (TaskExecutionRecord rec : records) {
                sb.append(String.format(
                    "  [%-9s] %-14s | %-8s | attempts=%d | %4d ms | %s%n",
                    rec.status(),
                    rec.taskId(),
                    rec.priority(),
                    rec.attempts(),
                    rec.durationMillis(),
                    rec.message()
                ));
            }
            sb.append(String.format(
                "Summary: completed=%d, failed=%d, skipped=%d, totalElapsed=%d ms%n",
                countByStatus(TaskStatus.COMPLETED),
                countByStatus(TaskStatus.FAILED),
                countByStatus(TaskStatus.SKIPPED),
                totalElapsedMillis
            ));
        }
        return sb.toString();
    }
}
