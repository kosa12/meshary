package io.meshary.model;

import java.util.List;

import org.jspecify.annotations.Nullable;

/** What the backup settings page shows: the chosen folder, a running backup, the last outcome and the backups found. */
public record BackupStatus(@Nullable String directory, @Nullable String directoryProblem, boolean running,
        @Nullable Outcome last, List<BackupInfo> backups) {

    public record Outcome(String finishedAt, boolean succeeded, String message) {}

    public record BackupInfo(String name, String createdAt, int files, long bytes, int problemFiles) {}
}
