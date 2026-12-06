package io.meshary.controller;

import io.meshary.model.AccountPrincipal;
import io.meshary.model.UploadSettings;
import io.meshary.service.UploadPolicy;
import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/settings/uploads")
@RequiredArgsConstructor
class UploadSettingsController {

    private final UploadPolicy policy;

    @GetMapping
    UploadSettings get() {
        return policy.current();
    }

    /** An empty or missing {@code maxFileBytes} restores the deployment default. */
    @PutMapping(consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    UploadSettings update(@AuthenticationPrincipal AccountPrincipal actor, @RequestParam(required = false) String maxFileBytes,
            @RequestParam(required = false) List<String> formats) {
        return policy.update(actor.getId(), parse(maxFileBytes), formats == null ? List.of() : formats);
    }

    private static Long parse(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException invalid) {
            return 0L;
        }
    }
}
