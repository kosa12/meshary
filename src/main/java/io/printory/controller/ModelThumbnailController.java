package io.printory.controller;

import io.printory.model.AccountPrincipal;
import io.printory.service.ModelThumbnails;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/models/{model}/thumbnail")
@RequiredArgsConstructor
class ModelThumbnailController {

    private final ModelThumbnails thumbnails;

    @GetMapping
    ResponseEntity<byte[]> get(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable UUID model) {
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).cacheControl(CacheControl.noStore())
                .body(thumbnails.read(principal.getId(), model));
    }

    @PutMapping(consumes = MediaType.IMAGE_PNG_VALUE)
    SavedThumbnail save(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable UUID model,
            @RequestParam(defaultValue = "false") boolean onlyIfMissing, HttpServletRequest request) throws IOException {
        var saved = thumbnails.save(principal.getId(), model, request.getInputStream(), onlyIfMissing);
        return new SavedThumbnail(saved.updatedAt(), saved.written());
    }

    /** {@code created} is false when onlyIfMissing found a thumbnail and left it alone. */
    record SavedThumbnail(long updatedAt, boolean created) {}
}
