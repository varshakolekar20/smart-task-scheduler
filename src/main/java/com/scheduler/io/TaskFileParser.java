package com.scheduler.io;

import com.scheduler.model.Priority;
import com.scheduler.model.Task;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

/**
 * Loads and saves task DAG definitions from pipe-delimited workflow files.
 * Format: id | name | priority | estimatedMillis | maxRetries | dep1,dep2
 */
public final class TaskFileParser {

    private TaskFileParser() {}

    public static List<Task> load(Path filePath) throws IOException {
        List<String> lines = Files.readAllLines(filePath, StandardCharsets.UTF_8);
        return parseLines(lines);
    }

    public static List<Task> parseLines(List<String> lines) {
        List<Task> tasks = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            String raw = lines.get(i).trim();
            if (raw.isEmpty() || raw.startsWith("#")) {
                continue;
            }
            tasks.add(parseLine(raw, i + 1));
        }
        return List.copyOf(tasks);
    }

    private static Task parseLine(String line, int lineNumber) {
        String[] parts = line.split("\\|", -1);
        if (parts.length < 5 || parts.length > 6) {
            throw new IllegalArgumentException(
                "Line " + lineNumber + ": expected 5 or 6 pipe-separated fields "
                    + "(id | name | priority | estimatedMillis | maxRetries | [deps]), found " + parts.length
            );
        }

        try {
            String id = parts[0].trim();
            String name = parts[1].trim();
            Priority priority = Priority.fromString(parts[2]);
            long estimatedMillis = Long.parseLong(parts[3].trim());
            int maxRetries = Integer.parseInt(parts[4].trim());
            List<String> deps = (parts.length == 6 && !parts[5].isBlank())
                ? Arrays.stream(parts[5].split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty() && !"-".equals(s))
                    .toList()
                : List.of();
            return new Task(id, name, priority, estimatedMillis, maxRetries, deps);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Line " + lineNumber + ": " + ex.getMessage(), ex);
        }
    }

    public static void save(Path filePath, Collection<Task> tasks) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("# id | name | priority | estimatedMillis | maxRetries | dependencies");
        for (Task task : tasks) {
            String deps = task.dependencies().isEmpty() ? "-" : String.join(",", task.dependencies());
            lines.add(String.join(" | ",
                task.id(),
                task.name(),
                task.priority().name(),
                Long.toString(task.estimatedMillis()),
                Integer.toString(task.maxRetries()),
                deps
            ));
        }
        if (filePath.getParent() != null) {
            Files.createDirectories(filePath.getParent());
        }
        Files.write(filePath, lines, StandardCharsets.UTF_8);
    }
}
