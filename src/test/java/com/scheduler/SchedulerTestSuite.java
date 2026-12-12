package com.scheduler;

import com.scheduler.engine.DependencyGraph;
import com.scheduler.engine.TaskScheduler;
import com.scheduler.io.TaskFileParser;
import com.scheduler.model.CycleDetectedException;
import com.scheduler.model.ExecutionReport;
import com.scheduler.model.MissingDependencyException;
import com.scheduler.model.Priority;
import com.scheduler.model.Task;
import com.scheduler.model.TaskExecutionRecord;
import com.scheduler.model.TaskStatus;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * Self-contained unit & integration test suite (zero external test dependencies).
 */
public final class SchedulerTestSuite {
    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) {
        runTest("priorityTopologicalOrder", SchedulerTestSuite::testPriorityTopologicalOrder);
        runTest("tieBreakingByDurationAndId", SchedulerTestSuite::testTieBreakingByDurationAndId);
        runTest("selfCycleDetection", SchedulerTestSuite::testSelfCycleDetection);
        runTest("multiNodeCyclePath", SchedulerTestSuite::testMultiNodeCyclePath);
        runTest("missingDependencyThrows", SchedulerTestSuite::testMissingDependencyThrows);
        runTest("duplicateTaskIdThrows", SchedulerTestSuite::testDuplicateTaskIdThrows);
        runTest("wavesAndCriticalPath", SchedulerTestSuite::testWavesAndCriticalPath);
        runTest("retryRecoveryOnTransientFailure", SchedulerTestSuite::testRetryRecoveryOnTransientFailure);
        runTest("failureIsolationSkipsDependentsOnly", SchedulerTestSuite::testFailureIsolationSkipsDependentsOnly);
        runTest("parallelVirtualThreadExecution", SchedulerTestSuite::testParallelVirtualThreadExecution);
        runTest("fileParserRoundTripAndValidation", SchedulerTestSuite::testFileParserRoundTripAndValidation);

        System.out.printf("%nTest Results: %d passed, %d failed%n", passed, failed);
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static void testPriorityTopologicalOrder() {
        TaskScheduler scheduler = new TaskScheduler();
        List<Task> tasks = List.of(
            new Task("root", "Root", Priority.MEDIUM, 10, 0, List.of()),
            new Task("low", "Low Task", Priority.LOW, 10, 0, List.of("root")),
            new Task("crit", "Critical Task", Priority.CRITICAL, 10, 0, List.of("root")),
            new Task("high", "High Task", Priority.HIGH, 10, 0, List.of("root")),
            new Task("final", "Final", Priority.CRITICAL, 10, 0, List.of("low", "crit", "high"))
        );

        ExecutionReport report = scheduler.plan(tasks);
        assertEquals(
            List.of("root", "crit", "high", "low", "final"),
            report.plannedOrder(),
            "Ready tasks must execute in descending priority order"
        );
    }

    private static void testTieBreakingByDurationAndId() {
        TaskScheduler scheduler = new TaskScheduler();
        List<Task> tasks = List.of(
            new Task("b-slow", "Slow B", Priority.HIGH, 200, 0, List.of()),
            new Task("a-fast", "Fast A", Priority.HIGH, 50, 0, List.of()),
            new Task("a-tie", "Tie A", Priority.HIGH, 50, 0, List.of())
        );

        ExecutionReport report = scheduler.plan(tasks);
        assertEquals(
            List.of("a-fast", "a-tie", "b-slow"),
            report.plannedOrder(),
            "Equal priority tasks should break ties by shorter duration then task ID"
        );
    }

    private static void testSelfCycleDetection() {
        List<Task> tasks = List.of(
            new Task("self", "Self Loop", Priority.HIGH, 10, 0, List.of("self"))
        );

        CycleDetectedException ex = assertThrows(
            CycleDetectedException.class,
            () -> DependencyGraph.build(tasks),
            "Self-dependency must raise CycleDetectedException"
        );
        assertEquals(List.of("self", "self"), ex.getCyclePath(), "Self cycle path mismatch");
    }

    private static void testMultiNodeCyclePath() {
        List<Task> tasks = List.of(
            new Task("init", "Init", Priority.HIGH, 10, 0, List.of()),
            new Task("a", "Step A", Priority.MEDIUM, 10, 0, List.of("init", "c")),
            new Task("b", "Step B", Priority.MEDIUM, 10, 0, List.of("a")),
            new Task("c", "Step C", Priority.MEDIUM, 10, 0, List.of("b"))
        );

        CycleDetectedException ex = assertThrows(
            CycleDetectedException.class,
            () -> DependencyGraph.build(tasks),
            "3-node cycle must be detected"
        );
        List<String> cycle = ex.getCyclePath();
        assertTrue(cycle.size() == 4, "Cycle path should contain 4 nodes (closing loop): " + cycle);
        assertEquals(cycle.getFirst(), cycle.getLast(), "Cycle path must start and end on the same node");
    }

    private static void testMissingDependencyThrows() {
        List<Task> tasks = List.of(
            new Task("deploy", "Deploy", Priority.CRITICAL, 20, 0, List.of("ghost-task"))
        );

        MissingDependencyException ex = assertThrows(
            MissingDependencyException.class,
            () -> DependencyGraph.build(tasks),
            "Unknown dependency must throw MissingDependencyException"
        );
        assertEquals("deploy", ex.getTaskId(), "Task ID mismatch");
        assertEquals("ghost-task", ex.getMissingDependencyId(), "Missing dep ID mismatch");
    }

    private static void testDuplicateTaskIdThrows() {
        List<Task> tasks = List.of(
            new Task("dup", "First", Priority.LOW, 10, 0, List.of()),
            new Task("dup", "Second", Priority.HIGH, 10, 0, List.of())
        );

        assertThrows(
            IllegalArgumentException.class,
            () -> DependencyGraph.build(tasks),
            "Duplicate task IDs must be rejected"
        );
    }

    private static void testWavesAndCriticalPath() {
        TaskScheduler scheduler = new TaskScheduler();
        List<Task> tasks = List.of(
            new Task("start", "Start", Priority.CRITICAL, 100, 0, List.of()),
            new Task("fast-branch", "Fast", Priority.HIGH, 50, 0, List.of("start")),
            new Task("slow-branch", "Slow", Priority.MEDIUM, 400, 0, List.of("start")),
            new Task("merge", "Merge", Priority.CRITICAL, 150, 0, List.of("fast-branch", "slow-branch"))
        );

        ExecutionReport report = scheduler.plan(tasks);
        assertEquals(3, report.parallelWaves().size(), "Expected 3 parallel waves");
        assertEquals(List.of("start", "slow-branch", "merge"), report.criticalPath(), "Critical path mismatch");
        assertEquals(650L, report.criticalPathMillis(), "Critical path duration mismatch");
    }

    private static void testRetryRecoveryOnTransientFailure() {
        TaskScheduler scheduler = new TaskScheduler();
        AtomicInteger attempts = new AtomicInteger(0);

        List<Task> tasks = List.of(
            new Task("flaky", "Flaky Network Call", Priority.HIGH, 10, 2, List.of(), () -> {
                if (attempts.incrementAndGet() < 3) {
                    throw new IllegalStateException("Temporary error");
                }
            }),
            new Task("downstream", "Downstream Step", Priority.MEDIUM, 10, 0, List.of("flaky"))
        );

        ExecutionReport report = scheduler.execute(tasks, new TaskScheduler.ExecutionConfig(false, 1L, false));
        Map<String, TaskExecutionRecord> byId = report.records().stream()
            .collect(Collectors.toMap(TaskExecutionRecord::taskId, r -> r));

        assertEquals(TaskStatus.COMPLETED, byId.get("flaky").status(), "Flaky task should recover on 3rd attempt");
        assertEquals(3, byId.get("flaky").attempts(), "Expected 3 total attempts");
        assertEquals(TaskStatus.COMPLETED, byId.get("downstream").status(), "Downstream task should run after recovery");
    }

    private static void testFailureIsolationSkipsDependentsOnly() {
        TaskScheduler scheduler = new TaskScheduler();
        List<String> executed = new ArrayList<>();

        List<Task> tasks = List.of(
            new Task("failing", "Failing Root", Priority.CRITICAL, 10, 1, List.of(), () -> {
                throw new RuntimeException("Boom");
            }),
            new Task("dependent", "Blocked Dependent", Priority.HIGH, 10, 0, List.of("failing"), () -> executed.add("dependent")),
            new Task("independent", "Independent Branch", Priority.MEDIUM, 10, 0, List.of(), () -> executed.add("independent"))
        );

        ExecutionReport report = scheduler.execute(tasks, new TaskScheduler.ExecutionConfig(false, 1L, false));
        Map<String, TaskExecutionRecord> byId = report.records().stream()
            .collect(Collectors.toMap(TaskExecutionRecord::taskId, r -> r));

        assertEquals(TaskStatus.FAILED, byId.get("failing").status(), "Root task should fail");
        assertEquals(2, byId.get("failing").attempts(), "Should exhaust 1 + 1 retry");
        assertEquals(TaskStatus.SKIPPED, byId.get("dependent").status(), "Dependent task must be skipped");
        assertEquals(TaskStatus.COMPLETED, byId.get("independent").status(), "Independent task must still complete");
        assertEquals(List.of("independent"), executed, "Dependent action must not have executed");
    }

    private static void testParallelVirtualThreadExecution() {
        TaskScheduler scheduler = new TaskScheduler();
        AtomicInteger counter = new AtomicInteger(0);

        List<Task> tasks = List.of(
            new Task("t1", "Task 1", Priority.HIGH, 10, 0, List.of(), counter::incrementAndGet),
            new Task("t2", "Task 2", Priority.HIGH, 10, 0, List.of(), counter::incrementAndGet),
            new Task("t3", "Task 3", Priority.CRITICAL, 10, 0, List.of("t1", "t2"), counter::incrementAndGet)
        );

        ExecutionReport report = scheduler.execute(tasks, new TaskScheduler.ExecutionConfig(true, 1L, false));
        assertEquals(3, counter.get(), "All 3 tasks should execute in parallel wave mode");
        assertEquals(3L, report.countByStatus(TaskStatus.COMPLETED), "All tasks must report COMPLETED");
    }

    private static void testFileParserRoundTripAndValidation() throws Exception {
        Path tempFile = Files.createTempFile("workflow-test-", ".wf");
        try {
            List<Task> original = List.of(
                new Task("a", "Step A", Priority.CRITICAL, 100, 1, List.of()),
                new Task("b", "Step B", Priority.LOW, 250, 0, List.of("a"))
            );
            TaskFileParser.save(tempFile, original);
            List<Task> loaded = TaskFileParser.load(tempFile);

            assertEquals(2, loaded.size(), "Loaded task count mismatch");
            assertEquals("a", loaded.get(0).id(), "Task A ID mismatch");
            assertEquals(List.of("a"), loaded.get(1).dependencies(), "Task B deps mismatch");

            assertThrows(
                IllegalArgumentException.class,
                () -> TaskFileParser.parseLines(List.of("bad | line | only-three")),
                "Malformed line must throw IllegalArgumentException"
            );
        } finally {
            Files.deleteIfExists(tempFile);
        }
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static void runTest(String name, ThrowingRunnable test) {
        try {
            test.run();
            passed++;
            System.out.println("[PASS] " + name);
        } catch (Throwable t) {
            failed++;
            System.out.println("[FAIL] " + name + " -> " + t.getMessage());
            t.printStackTrace(System.out);
        }
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void assertEquals(Object expected, Object actual, String message) {
        if (!java.util.Objects.equals(expected, actual)) {
            throw new AssertionError(message + " | expected=" + expected + ", actual=" + actual);
        }
    }

    private static <T extends Throwable> T assertThrows(Class<T> expectedType, ThrowingRunnable action, String message) {
        try {
            action.run();
        } catch (Throwable t) {
            if (expectedType.isInstance(t)) {
                return expectedType.cast(t);
            }
            throw new AssertionError(message + " | expected " + expectedType.getSimpleName() + ", got " + t.getClass().getSimpleName(), t);
        }
        throw new AssertionError(message + " | expected " + expectedType.getSimpleName() + " but nothing was thrown");
    }
}
