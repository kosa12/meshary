package io.meshary.model;

import java.util.List;

import org.jspecify.annotations.Nullable;

/** What the backup settings page shows: the chosen folder, a running backup, the last outcome and the backups found. */
public record BackupStatus(@Nullable String directory, @Nullable String directoryProblem, boolean running,
        @Nullable Outcome last, List<BackupInfo> backups, @Nullable Schedule schedule, @Nullable Restore restore,
        @Nullable LastRestore lastRestore) {

    public record Outcome(String finishedAt, boolean succeeded, String message) {}

    public record BackupInfo(String name, String createdAt, int files, long bytes, int problemFiles) {}

    /** {@code keep} applies after every backup; null keeps them all. {@code nextRun} is null while the schedule is off. */
    public record Schedule(boolean enabled, @Nullable String cron, @Nullable Integer keep, @Nullable String nextRun,
            String timeZone) {}

    /** A restore in progress: VERIFYING (with a file count), RESTARTING, or FAILED before anything was changed. */
    public record Restore(String phase, String backup, String message, int done, int total) {}

    /** How the last restore ended, read at startup from the file the restore wrote. */
    public record LastRestore(String backup, String at, boolean succeeded, String message) {}

    public BackupStatus withSchedule(Schedule schedule) {
        return new BackupStatus(directory, directoryProblem, running, last, backups, schedule, restore, lastRestore);
    }

    public BackupStatus withRestore(@Nullable Restore restore, @Nullable LastRestore lastRestore) {
        return new BackupStatus(directory, directoryProblem, running, last, backups, schedule, restore, lastRestore);
    }
}
