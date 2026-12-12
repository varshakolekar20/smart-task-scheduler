package com.scheduler.engine;

import com.scheduler.model.ExecutionReport;
import com.scheduler.model.Task;
import com.scheduler.model.TaskExecutionRecord;
import com.scheduler.model.TaskStatus;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Priority-aware topological scheduler with retry handling, failure isolation,
 * and optional parallel wave execution using Java 21 virtual threads.
 */
public final class TaskScheduler {

    public record ExecutionConfig(boolean parallelWaves, long retryDelayMillis, boolean simulateEstimatedTime) {
        public static ExecutionConfig defaults() {
            return new ExecutionConfig(false, 10L, false);
        }
    }

    /**
     * Validates the DAG and computes the priority-ordered execution plan without running tasks.
     */
    public ExecutionReport plan(Collection<Task> tasks) {
        DependencyGraph graph = DependencyGraph.build(tasks);
        List<Task> ordered = priorityTopologicalOrder(graph);
        List<List<String>> waves = graph.computeWaves().stream()
            .map(wave -> wave.stream().map(Task::id).toList())
            .toList();
        DependencyGraph.CriticalPathResult critical = graph.computeCriticalPath();

        return new ExecutionReport(
            ordered.stream().map(Task::id).toList(),
            waves,
            critical.path(),
            critical.totalMillis(),
            List.of(),
            0L
        );
    }

    /**
     * Plans and executes the task DAG using default sequential priority-queue execution.
     */
    public ExecutionReport execute(Collection<Task> tasks) {
        return execute(tasks, ExecutionConfig.defaults());
    }

    /**
     * Plans and executes the task DAG according to the provided execution configuration.
     */
    public ExecutionReport execute(Collection<Task> tasks, ExecutionConfig config) {
        DependencyGraph graph = DependencyGraph.build(tasks);
        List<Task> plannedTasks = priorityTopologicalOrder(graph);
        List<List<Task>> waves = graph.computeWaves();
        List<List<String>> waveIds = waves.stream()
            .map(wave -> wave.stream().map(Task::id).toList())
            .toList();
        DependencyGraph.CriticalPathResult critical = graph.computeCriticalPath();

        Map<String, Integer> waveLookup = new HashMap<>();
        for (int i = 0; i < waves.size(); i++) {
            for (Task t : waves.get(i)) {
                waveLookup.put(t.id(), i);
            }
        }

        long suiteStart = System.nanoTime();
        List<TaskExecutionRecord> records = config.parallelWaves()
            ? executeInParallelWaves(waves, config)
            : executeSequentially(plannedTasks, waveLookup, config);
        long totalElapsedMillis = (System.nanoTime() - suiteStart) / 1_000_000L;

        return new ExecutionReport(
            plannedTasks.stream().map(Task::id).toList(),
            waveIds,
            critical.path(),
            critical.totalMillis(),
            records,
            totalElapsedMillis
        );
    }

    private List<Task> priorityTopologicalOrder(DependencyGraph graph) {
        Map<String, Integer> inDegree = graph.copyInDegrees();
        PriorityQueue<Task> ready = new PriorityQueue<>(DependencyGraph.PRIORITY_ORDER);

        for (Task task : graph.tasksById().values()) {
            if (inDegree.get(task.id()) == 0) {
                ready.add(task);
            }
        }

        List<Task> ordered = new ArrayList<>(graph.tasksById().size());
        while (!ready.isEmpty()) {
            Task current = ready.poll();
            ordered.add(current);
            for (String dependentId : graph.dependentsOf(current.id())) {
                int remaining = inDegree.merge(dependentId, -1, Integer::sum);
                if (remaining == 0) {
                    ready.add(graph.tasksById().get(dependentId));
                }
            }
        }
        return List.copyOf(ordered);
    }

    private List<TaskExecutionRecord> executeSequentially(
        List<Task> plannedTasks,
        Map<String, Integer> waveLookup,
        ExecutionConfig config
    ) {
        Set<String> blockedIds = new HashSet<>();
        List<TaskExecutionRecord> records = new ArrayList<>(plannedTasks.size());

        for (Task task : plannedTasks) {
            TaskExecutionRecord record = runSingleTask(task, waveLookup.getOrDefault(task.id(), 0), blockedIds, config);
            if (record.status() != TaskStatus.COMPLETED) {
                blockedIds.add(task.id());
            }
            records.add(record);
        }
        return List.copyOf(records);
    }

    private List<TaskExecutionRecord> executeInParallelWaves(List<List<Task>> waves, ExecutionConfig config) {
        Set<String> blockedIds = ConcurrentHashMap.newKeySet();
        List<TaskExecutionRecord> allRecords = new ArrayList<>();

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int waveIdx = 0; waveIdx < waves.size(); waveIdx++) {
                final int currentWave = waveIdx;
                List<Task> wave = waves.get(waveIdx);
                List<Callable<TaskExecutionRecord>> callables = new ArrayList<>(wave.size());

                for (Task task : wave) {
                    callables.add(() -> runSingleTask(task, currentWave, blockedIds, config));
                }

                List<Future<TaskExecutionRecord>> futures = executor.invokeAll(callables);
                for (Future<TaskExecutionRecord> future : futures) {
                    TaskExecutionRecord record = future.get();
                    if (record.status() != TaskStatus.COMPLETED) {
                        blockedIds.add(record.taskId());
                    }
                    allRecords.add(record);
                }
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Scheduler execution interrupted", ex);
        } catch (ExecutionException ex) {
            throw new IllegalStateException("Unexpected scheduler execution failure", ex.getCause());
        }
        return List.copyOf(allRecords);
    }

    private TaskExecutionRecord runSingleTask(
        Task task,
        int waveIndex,
        Set<String> blockedIds,
        ExecutionConfig config
    ) {
        List<String> failedDeps = task.dependencies().stream()
            .filter(blockedIds::contains)
            .toList();
        if (!failedDeps.isEmpty()) {
            return new TaskExecutionRecord(
                task.id(),
                task.name(),
                task.priority(),
                TaskStatus.SKIPPED,
                0,
                0L,
                waveIndex,
                "Blocked by upstream failure/skip: " + String.join(", ", failedDeps)
            );
        }

        int maxAttempts = 1 + task.maxRetries();
        long startNano = System.nanoTime();
        String lastError = null;

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                if (config.simulateEstimatedTime() && task.estimatedMillis() > 0) {
                    Thread.sleep(Math.min(task.estimatedMillis(), 250L));
                }
                task.action().run();
                long elapsedMillis = (System.nanoTime() - startNano) / 1_000_000L;
                String msg = attempt == 1
                    ? "Completed"
                    : "Recovered on attempt " + attempt + " of " + maxAttempts;
                return new TaskExecutionRecord(
                    task.id(),
                    task.name(),
                    task.priority(),
                    TaskStatus.COMPLETED,
                    attempt,
                    elapsedMillis,
                    waveIndex,
                    msg
                );
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                long elapsedMillis = (System.nanoTime() - startNano) / 1_000_000L;
                return new TaskExecutionRecord(
                    task.id(),
                    task.name(),
                    task.priority(),
                    TaskStatus.FAILED,
                    attempt,
                    elapsedMillis,
                    waveIndex,
                    "Interrupted"
                );
            } catch (RuntimeException ex) {
                lastError = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
                if (attempt < maxAttempts && config.retryDelayMillis() > 0) {
                    try {
                        Thread.sleep(config.retryDelayMillis() * attempt);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
        }

        long elapsedMillis = (System.nanoTime() - startNano) / 1_000_000L;
        return new TaskExecutionRecord(
            task.id(),
            task.name(),
            task.priority(),
            TaskStatus.FAILED,
            maxAttempts,
            elapsedMillis,
            waveIndex,
            "Failed after " + maxAttempts + " attempt(s): " + lastError
        );
    }
}
