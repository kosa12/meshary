package io.meshary.service;

import io.meshary.exception.BackupNotConfiguredException;
import io.meshary.exception.InvalidBackupScheduleException;
import io.meshary.model.BackupStatus;
import io.meshary.model.BackupStatus.Schedule;
import io.meshary.repository.SettingsRepository;
import java.time.Duration;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;

/**
 * Opt-in scheduled backups. The schedule is a cron expression in the server's time zone. Runs missed while Meshary was
 * stopped are not made up: after a start the next run is the next matching time.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BackupSchedule {

    private static final String ENABLED = "backup.schedule.enabled";
    private static final String CRON = "backup.schedule.cron";
    /** Shortest allowed gap between two runs, so a typo such as {@code * * * * *} cannot keep the disk busy. */
    static final Duration MINIMUM_GAP = Duration.ofMinutes(15);
    private static final String EXAMPLE = "Use a cron expression such as 0 3 * * * (every day at 03:00).";

    private final SettingsRepository settings;
    private final Backups backups;
    private volatile @Nullable ZonedDateTime next;

    public BackupStatus status() {
        return backups.status().withSchedule(current());
    }

    public BackupStatus update(UUID actor, boolean enabled, @Nullable String cron, @Nullable String keep) {
        var text = cron == null || cron.isBlank() ? null : normalize(cron);
        if (text != null) {
            requireSpaced(parse(text));
        }
        if (enabled && text == null) {
            throw new InvalidBackupScheduleException("Enter a cron expression.");
        }
        if (enabled && settings.find(Backups.SETTING).isEmpty()) {
            throw new BackupNotConfiguredException();
        }
        var kept = parseKeep(keep);
        settings.put(ENABLED, Boolean.toString(enabled));
        if (text == null) {
            settings.delete(CRON);
        } else {
            settings.put(CRON, text);
        }
        if (kept == null) {
            settings.delete(Backups.KEEP);
        } else {
            settings.put(Backups.KEEP, Integer.toString(kept));
        }
        next = null;
        log.info("Backup schedule changed by administrator: enabled={} actor={}", enabled, actor);
        return status();
    }

    public Schedule current() {
        var enabled = enabled();
        var text = settings.find(CRON).orElse(null);
        String nextRun = null;
        if (enabled && text != null && settings.find(Backups.SETTING).isPresent()) {
            var upcoming = parse(text).next(ZonedDateTime.now());
            nextRun = upcoming == null ? null : upcoming.toInstant().toString();
        }
        return new Schedule(enabled, text, backups.keep(), nextRun, ZoneId.systemDefault().getId());
    }

    @Scheduled(initialDelayString = "PT30S", fixedDelayString = "PT20S")
    void tick() {
        tick(ZonedDateTime.now());
    }

    void tick(ZonedDateTime now) {
        var text = settings.find(CRON).orElse(null);
        if (!enabled() || text == null || settings.find(Backups.SETTING).isEmpty()) {
            next = null;
            return;
        }
        var due = next;
        if (due == null) {
            next = parse(text).next(now);
            return;
        }
        if (now.isBefore(due)) {
            return;
        }
        next = parse(text).next(now);
        backups.startScheduled();
    }

    private boolean enabled() {
        return settings.find(ENABLED).map(Boolean::parseBoolean).orElse(false);
    }

    private static String normalize(String cron) {
        return cron.trim().replaceAll("\\s+", " ");
    }

    /** Standard 5-field cron (minute first) or a macro such as {@code @daily}; Spring's own 6-field form also works. */
    static CronExpression parse(String text) {
        var expression = !text.startsWith("@") && text.split(" ").length == 5 ? "0 " + text : text;
        try {
            return CronExpression.parse(expression);
        } catch (IllegalArgumentException invalid) {
            throw new InvalidBackupScheduleException(EXAMPLE);
        }
    }

    private static void requireSpaced(CronExpression cron) {
        var first = cron.next(ZonedDateTime.now());
        var second = first == null ? null : cron.next(first);
        if (first == null || second == null) {
            throw new InvalidBackupScheduleException("That schedule never runs. " + EXAMPLE);
        }
        if (Duration.between(first, second).compareTo(MINIMUM_GAP) < 0) {
            throw new InvalidBackupScheduleException("Backups must be at least 15 minutes apart.");
        }
    }

    private static @Nullable Integer parseKeep(@Nullable String keep) {
        if (keep == null || keep.isBlank()) {
            return null;
        }
        try {
            var value = Integer.parseInt(keep.trim());
            if (value >= 1 && value <= 1000) {
                return value;
            }
        } catch (NumberFormatException invalid) {
            // Reported below.
        }
        throw new InvalidBackupScheduleException("Keep between 1 and 1000 backups, or leave it empty to keep them all.");
    }
}
