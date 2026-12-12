# Smart Task & Dependency Scheduler (Java 21)

A zero-dependency Java 21 problem-solving engine and CLI for **Directed Acyclic Graph (DAG)** workflow planning, **priority-aware topological scheduling**, **critical path analysis**, **retry/backoff recovery**, and **Java 21 virtual-thread parallel execution**.

---

## Problem Solved

Real-world build pipelines, ETL jobs, and microservice deployments involve tasks with strict prerequisite dependencies, varying priorities, transient failures, and opportunities for parallel execution. Naive sequential execution wastes time, while unvalidated dependencies can deadlock on cycles or cascade errors silently.

This project solves those problems cleanly using classic graph algorithms and modern Java 21 concurrency:

1. **Cycle Detection with Exact Path Reporting** — Uses a 3-color DFS (`UNVISITED` / `VISITING` / `VISITED`) to detect circular dependencies in $O(V + E)$ time and report the exact offending loop (e.g., `a -> b -> c -> a`).
2. **Priority-Aware Topological Scheduling** — Uses Kahn's algorithm backed by a `PriorityQueue` ordered by `Priority` weight (`CRITICAL > HIGH > MEDIUM > LOW`), then shorter estimated duration, then task ID.
3. **Parallel Execution Waves & Virtual Threads** — Groups tasks into dependency-safe parallel levels and optionally executes each wave concurrently using `Executors.newVirtualThreadPerTaskExecutor()`.
4. **Critical Path Method (CPM)** — Computes the longest weighted dependency chain across the DAG in $O(V + E)$ time to highlight the true runtime bottleneck.
5. **Retry & Failure Isolation** — Automatically retries transient task failures with linear backoff up to `maxRetries`; if an upstream task permanently fails, downstream dependents are marked `SKIPPED` while independent branches continue unaffected.

---

## Project Structure

```text
smart-task-scheduler/
├── .github/workflows/ci.yml              # GitHub Actions CI (JDK 21 compile, test, smoke run)
├── samples/deploy-pipeline.wf            # Sample 10-task CI/CD release DAG workflow
├── run.ps1                               # PowerShell compile, test, and demo runner
└── src/
    ├── main/java/com/scheduler/
    │   ├── Main.java                     # Application entrypoint
    │   ├── cli/SchedulerCli.java         # Interactive & flag-driven CLI
    │   ├── engine/
    │   │   ├── DependencyGraph.java      # DAG validation, cycle DFS, waves, critical path
    │   │   └── TaskScheduler.java        # Priority Kahn scheduler + virtual-thread executor
    │   ├── io/TaskFileParser.java        # Pipe-delimited workflow (.wf) reader/writer
    │   └── model/                        # Immutable Java 21 records, enums, exceptions
    └── test/java/com/scheduler/
        └── SchedulerTestSuite.java       # Self-contained unit & integration test suite
```

---

## Quick Start (Requires JDK 21+)

### Option 1: PowerShell Helper (Windows)

```powershell
# Compile, run all 11 tests, and execute the demo pipeline
.\run.ps1

# Run tests only
.\run.ps1 -TestOnly

# Run a custom workflow file in parallel virtual-thread wave mode
.\run.ps1 -File .\samples\deploy-pipeline.wf -Parallel
```

### Option 2: Standard `javac` / `java` Commands

```bash
# Compile main + test classes
mkdir -p out
javac --release 21 -d out $(find src/main/java src/test/java -name "*.java")

# Run automated test suite
java -cp out com.scheduler.SchedulerTestSuite

# Run built-in release pipeline + cycle detection demo
java -cp out com.scheduler.Main --demo --parallel

# Run interactive CLI menu
java -cp out com.scheduler.Main
```

---

## Sample Output (`--demo --parallel`)

- Plans 10 tasks across **7 parallel execution waves**
- Identifies the critical path (`checkout -> unit-tests -> build-api -> int-tests -> deploy-stg -> smoke-test -> notify`)
- Demonstrates automatic retry recovery when `int-tests` hits a simulated transient failure on attempt 1
- Catches and reports an injected `cycle-a -> cycle-b -> cycle-a` circular dependency

---

## Publish to GitHub to Get a Shareable Link

```bash
git remote add origin https://github.com/<your-username>/smart-task-scheduler.git
git branch -M main
git push -u origin main
```

Once pushed, your shareable link will be:
`https://github.com/<your-username>/smart-task-scheduler`
