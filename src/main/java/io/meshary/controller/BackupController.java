package io.meshary.controller;

import io.meshary.model.AccountPrincipal;
import io.meshary.model.BackupStatus;
import io.meshary.service.BackupSchedule;
import io.meshary.service.Backups;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/backups")
@RequiredArgsConstructor
class BackupController {

    private final Backups backups;
    private final BackupSchedule schedule;

    @GetMapping
    BackupStatus status() {
        return schedule.status();
    }

    /** A blank {@code directory} removes the setting. */
    @PutMapping(path = "/directory", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    BackupStatus setDirectory(@AuthenticationPrincipal AccountPrincipal actor, @RequestParam(required = false) String directory) {
        backups.setDirectory(actor.getId(), directory);
        return schedule.status();
    }

    /** A blank {@code cron} clears it; a blank {@code keep} keeps every backup. */
    @PutMapping(path = "/schedule", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    BackupStatus setSchedule(@AuthenticationPrincipal AccountPrincipal actor, @RequestParam(defaultValue = "false") boolean enabled,
            @RequestParam(required = false) String cron, @RequestParam(required = false) String keep) {
        return schedule.update(actor.getId(), enabled, cron, keep);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    void start(@AuthenticationPrincipal AccountPrincipal actor) {
        backups.start(actor.getId());
    }
}
