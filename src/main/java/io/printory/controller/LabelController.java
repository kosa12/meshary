package io.printory.controller;

import io.printory.model.AccountPrincipal;
import io.printory.model.LabelKind;
import io.printory.model.LabelSummary;
import io.printory.service.Labels;
import java.util.List;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
class LabelController {

    private static final String KINDS = "{kind:collections|tags}";
    private final Labels labels;

    @GetMapping("/api/v1/" + KINDS)
    List<LabelSummary> list(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable String kind) {
        return labels.list(principal.getId(), LabelKind.fromPath(kind));
    }

    @PostMapping(path = "/api/v1/" + KINDS, consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    LabelSummary create(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable String kind,
            @RequestParam(required = false) String name) {
        return labels.create(principal.getId(), LabelKind.fromPath(kind), name);
    }

    @PutMapping(path = "/api/v1/" + KINDS + "/{id}", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    LabelSummary rename(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable String kind,
            @PathVariable UUID id, @RequestParam(required = false) String name) {
        return labels.rename(principal.getId(), LabelKind.fromPath(kind), id, name);
    }

    @DeleteMapping("/api/v1/" + KINDS + "/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable String kind, @PathVariable UUID id) {
        labels.delete(principal.getId(), LabelKind.fromPath(kind), id);
    }

    @PutMapping("/api/v1/models/{model}/" + KINDS + "/{label}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void assign(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable UUID model, @PathVariable String kind,
            @PathVariable UUID label) {
        labels.assign(principal.getId(), LabelKind.fromPath(kind), model, label);
    }

    @DeleteMapping("/api/v1/models/{model}/" + KINDS + "/{label}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unassign(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable UUID model, @PathVariable String kind,
            @PathVariable UUID label) {
        labels.unassign(principal.getId(), LabelKind.fromPath(kind), model, label);
    }
}
