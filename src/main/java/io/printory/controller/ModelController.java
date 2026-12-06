package io.printory.controller;

import io.printory.model.AccountPrincipal;
import io.printory.model.BulkResult;
import io.printory.model.LibraryModel;
import io.printory.model.ModelFilter;
import io.printory.model.ModelMetadata;
import io.printory.model.ModelPage;
import io.printory.service.BulkModels;
import io.printory.service.ModelLibrary;
import java.util.List;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/models")
@RequiredArgsConstructor
class ModelController {

    private final ModelLibrary library;
    private final BulkModels bulk;

    @GetMapping
    ModelPage list(@AuthenticationPrincipal AccountPrincipal principal, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size, @RequestParam(required = false) String q, @RequestParam(required = false) String collection,
            @RequestParam(required = false) String tag, @RequestParam(required = false) String format,
            @RequestParam(defaultValue = "false") boolean favorite, @RequestParam(required = false) String sort) {
        return library.list(principal.getId(), page, size, ModelFilter.parse(q, collection, tag, format, favorite, sort));
    }

    @GetMapping("/{id}")
    LibraryModel get(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable UUID id) {
        return library.get(principal.getId(), id);
    }

    @PostMapping(consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    ResponseEntity<LibraryModel> create(@AuthenticationPrincipal AccountPrincipal principal, @ModelAttribute ModelMetadata metadata,
            @RequestParam(required = false) String importKey) {
        var created = library.create(principal.getId(), metadata, importKey);
        return ResponseEntity.status(created.isNew() ? HttpStatus.CREATED : HttpStatus.OK).body(created.model());
    }

    @PostMapping(path = "/bulk", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    BulkResult bulk(@AuthenticationPrincipal AccountPrincipal principal, @RequestParam(required = false) String action,
            @RequestParam(required = false) List<String> ids, @RequestParam(required = false) String label) {
        return bulk.apply(principal.getId(), action, ids, label);
    }

    @PutMapping(path = "/{id}", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    LibraryModel update(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable UUID id,
            @ModelAttribute ModelMetadata metadata) {
        return library.update(principal.getId(), id, metadata);
    }

    @PutMapping("/{id}/favorite")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void favorite(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable UUID id) {
        library.setFavorite(principal.getId(), id, true);
    }

    @DeleteMapping("/{id}/favorite")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unfavorite(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable UUID id) {
        library.setFavorite(principal.getId(), id, false);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable UUID id) {
        library.delete(principal.getId(), id);
    }
}
