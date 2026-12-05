package io.printory.controller;

import io.printory.exception.InvalidAccountDetailsException;
import io.printory.exception.SetupClosedException;
import io.printory.model.AccountPrincipal;
import io.printory.model.CsrfResponse;
import io.printory.model.CurrentUser;
import io.printory.model.SetupStatus;
import io.printory.service.AuthAccounts;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
class AuthController {

    private final AuthAccounts accounts;

    @GetMapping("/setup")
    SetupStatus setupStatus() {
        return new SetupStatus(accounts.setupRequired());
    }

    @PostMapping(path = "/setup", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    void setup(@RequestParam String username, @RequestParam String password) {
        if (!accounts.setupRequired()) {
            throw new SetupClosedException();
        }
        if (!AuthAccounts.validUsername(username) || !AuthAccounts.validSetupPassword(password)) {
            throw new InvalidAccountDetailsException();
        }
        if (!accounts.createFirstAdministrator(username, password)) {
            throw new SetupClosedException();
        }
    }

    @GetMapping("/auth/csrf")
    CsrfResponse csrf(@RequestAttribute("_csrf") CsrfToken token) {
        return new CsrfResponse(token.getHeaderName(), token.getToken());
    }

    @GetMapping("/me")
    CurrentUser me(@AuthenticationPrincipal AccountPrincipal principal) {
        return new CurrentUser(principal.getId(), principal.getUsername(), principal.getRole());
    }

}
