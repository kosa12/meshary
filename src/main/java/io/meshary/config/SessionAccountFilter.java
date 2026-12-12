package io.meshary.config;

import io.meshary.exception.UnexpectedServerException;
import io.meshary.model.AccountPrincipal;
import io.meshary.service.AuthAccounts;
import io.meshary.service.PersistentSignIns;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;

import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.NonNull;
import org.slf4j.MDC;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

@RequiredArgsConstructor
final class SessionAccountFilter extends OncePerRequestFilter {

    private final AuthAccounts accounts;
    private final PersistentSignIns signIns;
    private final SignInCookie cookie;
    private final HandlerExceptionResolver errors;
    private final HttpSessionSecurityContextRepository contexts = new HttpSessionSecurityContextRepository();
    private final SecurityContextLogoutHandler logout = new SecurityContextLogoutHandler();

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response, @NonNull FilterChain chain)
            throws ServletException, IOException {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null) {
            try {
                authentication = restore(request, response);
            } catch (RuntimeException failure) {
                errors.resolveException(request, response, null, new UnexpectedServerException(failure));
                return;
            }
        }
        if (authentication != null && authentication.getPrincipal() instanceof AccountPrincipal principal) {
            try {
                var current = accounts.currentUser(principal);
                if (current.isEmpty()) {
                    logout.logout(request, response, authentication);
                } else {
                    request.setAttribute("mesharyUser", current.get());
                }
            } catch (RuntimeException failure) {
                errors.resolveException(request, response, null, new UnexpectedServerException(failure));
                return;
            }
        }
        // For RequestLog and every line logged while serving this request; RequestLog clears it.
        if (authentication != null && authentication.getPrincipal() instanceof AccountPrincipal principal) {
            MDC.put("account", principal.getId().toString());
        }
        chain.doFilter(request, response);
    }

    /** Signs the browser back in from its long-lived cookie when the in-memory session is gone, e.g. after a restart. */
    private UsernamePasswordAuthenticationToken restore(HttpServletRequest request, HttpServletResponse response) {
        var token = SignInCookie.read(request);
        if (token == null) {
            return null;
        }
        var principal = signIns.restore(token);
        if (principal.isEmpty()) {
            cookie.clear(response);
            return null;
        }
        var authentication = UsernamePasswordAuthenticationToken.authenticated(principal.get(), null, principal.get().getAuthorities());
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        contexts.saveContext(context, request, response);
        return authentication;
    }
}
