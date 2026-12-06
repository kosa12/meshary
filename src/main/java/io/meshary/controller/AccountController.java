package io.meshary.controller;

import io.meshary.model.AccountPrincipal;
import io.meshary.model.AccountRole;
import io.meshary.model.AccountSummary;
import io.meshary.model.StorageUsage;
import io.meshary.service.AccountManagement;
import java.util.List;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
class AccountController {

    private final AccountManagement accounts;

    @GetMapping("/admin/accounts")
    List<AccountSummary> list() {
        return accounts.list();
    }

    @PostMapping(path = "/admin/accounts", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    AccountSummary create(@RequestParam String username, @RequestParam String password, @RequestParam AccountRole role) {
        return accounts.create(username, password, role);
    }

    @PostMapping(path = "/admin/accounts/{id}/enabled", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setEnabled(@AuthenticationPrincipal AccountPrincipal actor, @PathVariable UUID id, @RequestParam boolean enabled) {
        accounts.setEnabled(actor, id, enabled);
    }

    @PostMapping(path = "/admin/accounts/{id}/username", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void rename(@AuthenticationPrincipal AccountPrincipal actor, @PathVariable UUID id, @RequestParam String username) {
        accounts.rename(actor, id, username);
    }

    /** An empty quota removes the limit. */
    @PostMapping(path = "/admin/accounts/{id}/quota", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setQuota(@AuthenticationPrincipal AccountPrincipal actor, @PathVariable UUID id,
            @RequestParam(required = false) String quotaBytes) {
        accounts.setQuota(actor, id, parseQuota(quotaBytes));
    }

    @GetMapping("/me/storage")
    StorageUsage storage(@AuthenticationPrincipal AccountPrincipal principal) {
        return accounts.storage(principal.getId());
    }

    private static Long parseQuota(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException invalid) {
            return -1L;
        }
    }

    @PostMapping(path = "/admin/accounts/{id}/password", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void resetPassword(@AuthenticationPrincipal AccountPrincipal actor, @PathVariable UUID id, @RequestParam String password) {
        accounts.resetPassword(actor, id, password);
    }

    @PostMapping(path = "/me/mesh-color", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setMeshColor(@AuthenticationPrincipal AccountPrincipal principal, @RequestParam String color) {
        accounts.setMeshColor(principal.getId(), color);
    }

    @PostMapping(path = "/me/password", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void changePassword(@AuthenticationPrincipal AccountPrincipal principal, @RequestParam String currentPassword,
            @RequestParam String newPassword) {
        accounts.changePassword(principal, currentPassword, newPassword);
    }
}
