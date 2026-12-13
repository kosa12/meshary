package io.meshary.controller;

import io.meshary.model.AccountPrincipal;
import io.meshary.model.NewDraft;
import io.meshary.model.PublishedRevision;
import io.meshary.service.Revisions;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/models/{model}/drafts")
@RequiredArgsConstructor
class RevisionController {

    private final Revisions revisions;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    NewDraft start(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable UUID model,
            @RequestParam(required = false) UUID revision) {
        return revisions.startDraft(principal.getId(), model, revision);
    }

    @DeleteMapping("/{draft}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void discard(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable UUID model, @PathVariable UUID draft) {
        revisions.discard(principal.getId(), model, draft);
    }

    @PostMapping("/{draft}/publish")
    @ResponseStatus(HttpStatus.CREATED)
    PublishedRevision publish(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable UUID model,
            @PathVariable UUID draft, @RequestParam(required = false) String changelog) {
        return revisions.publish(principal.getId(), model, draft, changelog);
    }
}
