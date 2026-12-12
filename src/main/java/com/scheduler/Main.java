package com.scheduler;

import com.scheduler.cli.SchedulerCli;

/**
 * Application entrypoint for the Smart Task & Dependency Scheduler.
 */
public final class Main {
    private Main() {}

    public static void main(String[] args) {
        int exitCode = new SchedulerCli().run(args);
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }
}
