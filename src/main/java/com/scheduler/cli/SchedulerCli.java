package com.scheduler.cli;

import com.scheduler.engine.TaskScheduler;
import com.scheduler.io.TaskFileParser;
import com.scheduler.model.CycleDetectedException;
import com.scheduler.model.ExecutionReport;
import com.scheduler.model.MissingDependencyException;
import com.scheduler.model.Priority;
import com.scheduler.model.Task;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Scanner;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Command-line interface supporting both non-interactive flags and an interactive menu.
 */
public final class SchedulerCli {
    private final TaskScheduler scheduler = new TaskScheduler();

    public int run(String[] args) {
        if (args.length == 0) {
            runInteractive();
            return 0;
        }

        boolean parallel = false;
        boolean planOnly = false;
        String fileArg = null;
        boolean demo = false;

        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--help", "-h" -> {
                    printUsage();
                    return 0;
                }
                case "--demo" -> demo = true;
                case "--parallel" -> parallel = true;
                case "--plan-only" -> planOnly = true;
                case "--file", "-f" -> {
                    if (i + 1 >= args.length) {
                        System.err.println("Missing path after " + args[i]);
                        return 1;
                    }
                    fileArg = args[++i];
                }
                default -> {
                    System.err.println("Unknown argument: " + args[i]);
                    printUsage();
                    return 1;
                }
            }
        }

        if (demo) {
            runDemo(parallel);
            return 0;
        }

        if (fileArg != null) {
            return runFromFile(Path.of(fileArg), parallel, planOnly);
        }

        printUsage();
        return 1;
    }

    private int runFromFile(Path path, boolean parallel, boolean planOnly) {
        try {
            List<Task> tasks = TaskFileParser.load(path);
            TaskScheduler.ExecutionConfig config = new TaskScheduler.ExecutionConfig(parallel, 25L, false);
            ExecutionReport report = planOnly ? scheduler.plan(tasks) : scheduler.execute(tasks, config);
            System.out.println(report.formatSummary());
            return 0;
        } catch (IOException | RuntimeException ex) {
            System.err.println("Error: " + ex.getMessage());
            return 1;
        }
    }

    private void runDemo(boolean parallel) {
        System.out.println("=== Smart Task & Dependency Scheduler Demo ===");
        List<Task> pipeline = buildSamplePipelineWithTransientRetry();
        TaskScheduler.ExecutionConfig config = new TaskScheduler.ExecutionConfig(parallel, 15L, true);
        ExecutionReport report = scheduler.execute(pipeline, config);
        System.out.println(report.formatSummary());

        System.out.println("=== Cycle Detection Demo ===");
        List<Task> cyclic = new ArrayList<>(pipeline);
        cyclic.add(new Task("cycle-a", "Cyclic Step A", Priority.HIGH, 50, 0, List.of("cycle-b")));
        cyclic.add(new Task("cycle-b", "Cyclic Step B", Priority.HIGH, 50, 0, List.of("cycle-a")));
        try {
            scheduler.plan(cyclic);
        } catch (CycleDetectedException ex) {
            System.out.println("Caught expected cycle: " + ex.getMessage());
        }
    }

    private void runInteractive() {
        List<Task> tasks = new ArrayList<>(buildSamplePipelineWithTransientRetry());
        Scanner scanner = new Scanner(System.in);

        System.out.println("Smart Task & Dependency Scheduler (Java 21)");
        System.out.println("Loaded default 10-task release pipeline.");

        while (true) {
            System.out.println("\nChoose an option:");
            System.out.println("  1. View current tasks");
            System.out.println("  2. Add a task");
            System.out.println("  3. Plan execution (topological order, waves & critical path)");
            System.out.println("  4. Execute pipeline (sequential priority queue)");
            System.out.println("  5. Execute pipeline (parallel waves via Java 21 virtual threads)");
            System.out.println("  6. Load workflow from file");
            System.out.println("  7. Save workflow to file");
            System.out.println("  8. Reset to sample pipeline");
            System.out.println("  0. Exit");
            System.out.print("> ");

            String choice = scanner.nextLine().trim();
            switch (choice) {
                case "1" -> printTasks(tasks);
                case "2" -> addTaskInteractive(scanner, tasks);
                case "3" -> printSafe(() -> System.out.println(scheduler.plan(tasks).formatSummary()));
                case "4" -> printSafe(() -> System.out.println(
                    scheduler.execute(tasks, new TaskScheduler.ExecutionConfig(false, 15L, true)).formatSummary()
                ));
                case "5" -> printSafe(() -> System.out.println(
                    scheduler.execute(tasks, new TaskScheduler.ExecutionConfig(true, 15L, true)).formatSummary()
                ));
                case "6" -> {
                    System.out.print("Enter workflow file path: ");
                    Path path = Path.of(scanner.nextLine().trim());
                    printSafe(() -> {
                        try {
                            List<Task> loaded = TaskFileParser.load(path);
                            tasks.clear();
                            tasks.addAll(loaded);
                            System.out.println("Loaded " + tasks.size() + " tasks.");
                        } catch (IOException ex) {
                            throw new RuntimeException(ex.getMessage(), ex);
                        }
                    });
                }
                case "7" -> {
                    System.out.print("Enter output file path: ");
                    Path path = Path.of(scanner.nextLine().trim());
                    printSafe(() -> {
                        try {
                            TaskFileParser.save(path, tasks);
                            System.out.println("Saved " + tasks.size() + " tasks to " + path);
                        } catch (IOException ex) {
                            throw new RuntimeException(ex.getMessage(), ex);
                        }
                    });
                }
                case "8" -> {
                    tasks.clear();
                    tasks.addAll(buildSamplePipelineWithTransientRetry());
                    System.out.println("Reset to sample pipeline.");
                }
                case "0" -> {
                    System.out.println("Goodbye!");
                    return;
                }
                default -> System.out.println("Invalid option: " + choice);
            }
        }
    }

    private static void printTasks(List<Task> tasks) {
        if (tasks.isEmpty()) {
            System.out.println("(No tasks loaded)");
            return;
        }
        for (Task t : tasks) {
            System.out.printf("  %-12s | %-28s | %-8s | %4d ms | retries=%d | deps=%s%n",
                t.id(), t.name(), t.priority(), t.estimatedMillis(), t.maxRetries(), t.dependencies());
        }
    }

    private static void addTaskInteractive(Scanner scanner, List<Task> tasks) {
        try {
            System.out.print("Task ID: ");
            String id = scanner.nextLine().trim();
            System.out.print("Task Name: ");
            String name = scanner.nextLine().trim();
            System.out.print("Priority (LOW, MEDIUM, HIGH, CRITICAL): ");
            Priority priority = Priority.fromString(scanner.nextLine());
            System.out.print("Estimated duration (ms): ");
            long millis = Long.parseLong(scanner.nextLine().trim());
            System.out.print("Max retries: ");
            int retries = Integer.parseInt(scanner.nextLine().trim());
            System.out.print("Dependencies (comma-separated IDs, or blank): ");
            String rawDeps = scanner.nextLine().trim();
            List<String> deps = rawDeps.isEmpty()
                ? List.of()
                : Arrays.stream(rawDeps.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
            tasks.add(new Task(id, name, priority, millis, retries, deps));
            System.out.println("Added task '" + id + "'.");
        } catch (RuntimeException ex) {
            System.out.println("Could not add task: " + ex.getMessage());
        }
    }

    private static void printSafe(Runnable action) {
        try {
            action.run();
        } catch (CycleDetectedException | MissingDependencyException | IllegalArgumentException ex) {
            System.out.println("Validation error: " + ex.getMessage());
        } catch (RuntimeException ex) {
            System.out.println("Error: " + ex.getMessage());
        }
    }

    private static List<Task> buildSamplePipelineWithTransientRetry() {
        AtomicInteger intTestAttempts = new AtomicInteger(0);
        return List.of(
            new Task("checkout", "Checkout Source Code", Priority.CRITICAL, 60, 1, List.of()),
            new Task("lint", "Static Code Analysis", Priority.HIGH, 80, 0, List.of("checkout")),
            new Task("unit-tests", "Run Unit Test Suite", Priority.CRITICAL, 140, 1, List.of("checkout")),
            new Task("sec-scan", "Dependency Security Scan", Priority.HIGH, 110, 1, List.of("checkout")),
            new Task("build-api", "Compile & Package Service", Priority.CRITICAL, 160, 1, List.of("lint", "unit-tests")),
            new Task("build-ui", "Bundle Frontend Assets", Priority.MEDIUM, 120, 0, List.of("lint")),
            new Task(
                "int-tests",
                "Integration Test Suite",
                Priority.HIGH,
                180,
                2,
                List.of("build-api", "sec-scan"),
                () -> {
                    if (intTestAttempts.incrementAndGet() == 1) {
                        throw new IllegalStateException("Transient testcontainer timeout");
                    }
                }
            ),
            new Task("deploy-stg", "Deploy to Staging Cluster", Priority.CRITICAL, 130, 1, List.of("build-api", "build-ui", "int-tests")),
            new Task("smoke-test", "Post-Deploy Health Check", Priority.CRITICAL, 70, 2, List.of("deploy-stg")),
            new Task("notify", "Publish Release Summary", Priority.LOW, 40, 0, List.of("smoke-test"))
        );
    }

    private static void printUsage() {
        System.out.println("""
            Usage: java -cp out com.scheduler.Main [options]
              (no args)              Start interactive CLI mode
              --demo                 Run sample release pipeline + cycle detection demo
              --file, -f <path>      Load workflow file (.wf) and execute
              --plan-only            Analyze DAG, waves, and critical path without executing
              --parallel             Execute each DAG wave concurrently using virtual threads
              --help, -h             Show this help message
            """);
    }
}
