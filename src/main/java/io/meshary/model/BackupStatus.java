package io.meshary.model;

import java.util.List;

import org.jspecify.annotations.Nullable;

/** What the backup settings page shows: the chosen folder, a running backup, the last outcome and the backups found. */
public record BackupStatus(@Nullable String directory, @Nullable String directoryProblem, boolean running,
        @Nullable Outcome last, List<BackupInfo> backups, @Nullable Schedule schedule) {

    public record Outcome(String finishedAt, boolean succeeded, String message) {}

    public record BackupInfo(String name, String createdAt, int files, long bytes, int problemFiles) {}

    /** {@code keep} applies after every backup; null keeps them all. {@code nextRun} is null while the schedule is off. */
    public record Schedule(boolean enabled, @Nullable String cron, @Nullable Integer keep, @Nullable String nextRun,
            String timeZone) {}

    public BackupStatus withSchedule(Schedule schedule) {
        return new BackupStatus(directory, directoryProblem, running, last, backups, schedule);
    }
}
