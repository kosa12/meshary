package io.meshary.controller;

import io.meshary.model.AccountPrincipal;
import io.meshary.service.BlobStore;
import io.meshary.service.StorageCleanup;

import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
class StorageCleanupController {

    private final StorageCleanup cleanup;

    @PostMapping("/api/v1/admin/storage/cleanup")
    BlobStore.CleanupResult run(@AuthenticationPrincipal AccountPrincipal actor) {
        return cleanup.run(actor.getId());
    }
}
