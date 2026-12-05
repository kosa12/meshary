package io.printory.config;

import io.printory.exception.UnexpectedServerException;
import io.printory.model.AccountPrincipal;
import io.printory.service.AuthAccounts;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;

import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.NonNull;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

@RequiredArgsConstructor
final class SessionAccountFilter extends OncePerRequestFilter {

    private final AuthAccounts accounts;
    private final HandlerExceptionResolver errors;
    private final SecurityContextLogoutHandler logout = new SecurityContextLogoutHandler();

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response, @NonNull FilterChain chain)
            throws ServletException, IOException {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AccountPrincipal principal) {
            try {
                if (!accounts.sessionIsCurrent(principal)) {
                    logout.logout(request, response, authentication);
                }
            } catch (RuntimeException failure) {
                errors.resolveException(request, response, null, new UnexpectedServerException(failure));
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
