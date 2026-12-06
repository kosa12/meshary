package io.meshary.controller;

import io.meshary.model.AccountPrincipal;
import io.meshary.model.DraftFile;
import io.meshary.model.RevisionSummary;
import io.meshary.service.DraftFiles;
import io.meshary.service.Revisions;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/models/{model}/revisions")
@RequiredArgsConstructor
class RevisionHistoryController {

    private final Revisions revisions;
    private final DraftFiles files;

    @GetMapping
    List<RevisionSummary> list(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable UUID model) {
        return revisions.list(principal.getId(), model);
    }

    @PutMapping("/{revision}/current")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void makeCurrent(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable UUID model, @PathVariable UUID revision) {
        revisions.makeCurrent(principal.getId(), model, revision);
    }

    @GetMapping("/{revision}/files")
    List<DraftFile> files(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable UUID model,
            @PathVariable UUID revision) {
        return files.listPublished(principal.getId(), model, revision);
    }

    @GetMapping("/{revision}/files/{file}")
    void download(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable UUID model,
            @PathVariable UUID revision, @PathVariable UUID file, HttpServletResponse response) throws IOException {
        FileResponses.sendPublished(files.openPublished(principal.getId(), model, revision, file), response);
    }
}
