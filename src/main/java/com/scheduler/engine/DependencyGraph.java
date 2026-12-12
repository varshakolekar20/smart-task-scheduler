package com.scheduler.engine;

import com.scheduler.model.CycleDetectedException;
import com.scheduler.model.MissingDependencyException;
import com.scheduler.model.Task;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;

/**
 * Validated Directed Acyclic Graph (DAG) representation of tasks and their dependencies.
 */
public final class DependencyGraph {
    public static final Comparator<Task> PRIORITY_ORDER = Comparator
        .comparingInt((Task t) -> t.priority().weight()).reversed()
        .thenComparingLong(Task::estimatedMillis)
        .thenComparing(Task::id);

    private enum VisitState {
        UNVISITED, VISITING, VISITED
    }

    public record CriticalPathResult(List<String> path, long totalMillis) {}

    private final Map<String, Task> tasksById;
    private final Map<String, List<String>> dependents;
    private final Map<String, Integer> baseInDegree;

    private DependencyGraph(
        Map<String, Task> tasksById,
        Map<String, List<String>> dependents,
        Map<String, Integer> baseInDegree
    ) {
        this.tasksById = Collections.unmodifiableMap(tasksById);
        this.dependents = Collections.unmodifiableMap(dependents);
        this.baseInDegree = Collections.unmodifiableMap(baseInDegree);
    }

    /**
     * Validates duplicate IDs, missing dependencies, and circular dependencies.
     */
    public static DependencyGraph build(Collection<Task> tasks) {
        Map<String, Task> byId = new LinkedHashMap<>();
        for (Task task : tasks) {
            if (byId.putIfAbsent(task.id(), task) != null) {
                throw new IllegalArgumentException("Duplicate task id: '" + task.id() + "'");
            }
        }

        Map<String, List<String>> dependentsMap = new LinkedHashMap<>();
        Map<String, Integer> inDegreeMap = new LinkedHashMap<>();
        for (String id : byId.keySet()) {
            dependentsMap.put(id, new ArrayList<>());
            inDegreeMap.put(id, 0);
        }

        for (Task task : byId.values()) {
            for (String depId : task.dependencies()) {
                if (!byId.containsKey(depId)) {
                    throw new MissingDependencyException(task.id(), depId);
                }
                dependentsMap.get(depId).add(task.id());
                inDegreeMap.merge(task.id(), 1, Integer::sum);
            }
        }

        detectCycles(byId, dependentsMap);
        return new DependencyGraph(byId, dependentsMap, inDegreeMap);
    }

    private static void detectCycles(Map<String, Task> byId, Map<String, List<String>> dependentsMap) {
        Map<String, VisitState> state = new HashMap<>();
        for (String id : byId.keySet()) {
            state.put(id, VisitState.UNVISITED);
        }
        List<String> dfsPath = new ArrayList<>();

        for (String id : byId.keySet()) {
            if (state.get(id) == VisitState.UNVISITED) {
                dfsCheck(id, dependentsMap, state, dfsPath);
            }
        }
    }

    private static void dfsCheck(
        String current,
        Map<String, List<String>> dependentsMap,
        Map<String, VisitState> state,
        List<String> dfsPath
    ) {
        state.put(current, VisitState.VISITING);
        dfsPath.add(current);

        for (String next : dependentsMap.get(current)) {
            VisitState nextState = state.get(next);
            if (nextState == VisitState.VISITING) {
                int cycleStart = dfsPath.indexOf(next);
                List<String> cycle = new ArrayList<>(dfsPath.subList(cycleStart, dfsPath.size()));
                cycle.add(next);
                throw new CycleDetectedException(cycle);
            }
            if (nextState == VisitState.UNVISITED) {
                dfsCheck(next, dependentsMap, state, dfsPath);
            }
        }

        dfsPath.removeLast();
        state.put(current, VisitState.VISITED);
    }

    public Map<String, Task> tasksById() {
        return tasksById;
    }

    public List<String> dependentsOf(String taskId) {
        return dependents.getOrDefault(taskId, List.of());
    }

    public Map<String, Integer> copyInDegrees() {
        return new HashMap<>(baseInDegree);
    }

    /**
     * Groups tasks into parallel execution waves based on longest dependency depth.
     */
    public List<List<Task>> computeWaves() {
        Map<String, Integer> inDegree = copyInDegrees();
        Queue<Task> currentWave = new ArrayDeque<>();
        for (Task task : tasksById.values()) {
            if (inDegree.get(task.id()) == 0) {
                currentWave.add(task);
            }
        }

        List<List<Task>> waves = new ArrayList<>();
        while (!currentWave.isEmpty()) {
            List<Task> waveTasks = new ArrayList<>(currentWave);
            waveTasks.sort(PRIORITY_ORDER);
            waves.add(List.copyOf(waveTasks));

            Queue<Task> nextWave = new ArrayDeque<>();
            for (Task completed : waveTasks) {
                for (String depId : dependentsOf(completed.id())) {
                    int remaining = inDegree.merge(depId, -1, Integer::sum);
                    if (remaining == 0) {
                        nextWave.add(tasksById.get(depId));
                    }
                }
            }
            currentWave = nextWave;
        }
        return List.copyOf(waves);
    }

    /**
     * Computes the critical path (longest estimated-duration chain) across the DAG.
     */
    public CriticalPathResult computeCriticalPath() {
        if (tasksById.isEmpty()) {
            return new CriticalPathResult(List.of(), 0L);
        }

        Map<String, Long> longestTime = new HashMap<>();
        Map<String, String> predecessor = new HashMap<>();
        List<List<Task>> waves = computeWaves();

        String endNode = null;
        long maxTime = -1L;

        for (List<Task> wave : waves) {
            for (Task task : wave) {
                long bestDepTime = 0L;
                String bestPrev = null;
                for (String depId : task.dependencies()) {
                    long candidate = longestTime.getOrDefault(depId, 0L);
                    if (candidate > bestDepTime || (candidate == bestDepTime && bestPrev == null)) {
                        bestDepTime = candidate;
                        bestPrev = depId;
                    }
                }
                long total = bestDepTime + task.estimatedMillis();
                longestTime.put(task.id(), total);
                if (bestPrev != null) {
                    predecessor.put(task.id(), bestPrev);
                }
                if (total > maxTime) {
                    maxTime = total;
                    endNode = task.id();
                }
            }
        }

        List<String> path = new ArrayList<>();
        for (String cursor = endNode; cursor != null; cursor = predecessor.get(cursor)) {
            path.add(cursor);
        }
        Collections.reverse(path);
        return new CriticalPathResult(List.copyOf(path), Math.max(0L, maxTime));
    }
}
