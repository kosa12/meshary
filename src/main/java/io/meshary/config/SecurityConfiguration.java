package io.meshary.config;

import io.meshary.exception.AuthenticationRequiredException;
import io.meshary.exception.CsrfValidationException;
import io.meshary.exception.ForbiddenOperationException;
import io.meshary.exception.InvalidCredentialsException;
import io.meshary.exception.TooManyRequestsException;
import io.meshary.exception.UnexpectedServerException;
import io.meshary.service.PersistentSignIns;
import io.meshary.model.AccountPrincipal;
import io.meshary.service.AuthAccounts;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.function.Supplier;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestHandler;
import org.springframework.security.web.csrf.XorCsrfTokenRequestAttributeHandler;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.servlet.HandlerExceptionResolver;

@Slf4j
@Configuration(proxyBeanMethods = false)
class SecurityConfiguration {

    private static final String LOGIN = "/api/v1/auth/login";
    // Same-origin only. 'wasm-unsafe-eval' is for the STEP converter, blob: for its worker and generated thumbnails,
    // inline styles for the viewer's canvas sizing.
    private static final String CONTENT_SECURITY_POLICY = "default-src 'self'; script-src 'self' 'wasm-unsafe-eval'; "
            + "style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; connect-src 'self' blob: data:; "
            + "worker-src 'self' blob:; font-src 'self'; object-src 'none'; base-uri 'self'; form-action 'self'; "
            + "frame-ancestors 'none'";
    // The STEP converter (occt-import-js) builds functions with new Function(), so its worker script, and only that
    // script, may also evaluate strings. The worker has no DOM access, and the page itself keeps the strict policy above.
    private static final String WORKER_CONTENT_SECURITY_POLICY = CONTENT_SECURITY_POLICY.replace(
            "script-src 'self' 'wasm-unsafe-eval'", "script-src 'self' 'wasm-unsafe-eval' 'unsafe-eval'");
    private static final java.util.regex.Pattern MESH_WORKER = java.util.regex.Pattern.compile("/assets/mesh\\.worker-[\\w-]+\\.js");
    private static final String PERMISSIONS_POLICY = "camera=(), microphone=(), geolocation=(), payment=(), usb=()";
    private static final String DRAFT_UPLOAD = "/api/v1/models/{model}/drafts/{draft}/files/{file}";

    @Bean
    PasswordEncoder passwordEncoder() {
        // Cost 12 (about 4 times the work of the library default of 10). Older hashes are upgraded when their owner signs in.
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http, AuthAccounts accounts, PersistentSignIns signIns,
            @Value("${server.servlet.session.cookie.secure:false}") boolean secureCookies,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver errors) {
        var loginMatcher = PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, LOGIN);
        var attempts = new LoginAttempts(System::nanoTime);
        var signInCookie = new SignInCookie(secureCookies, signIns.ttl());

        return http
                .csrf(csrf -> csrf.csrfTokenRequestHandler(draftUploadCsrf()))
                .headers(headers -> headers
                        .addHeaderWriter((request, response) -> response.setHeader("Content-Security-Policy",
                                MESH_WORKER.matcher(request.getRequestURI()).matches()
                                        ? WORKER_CONTENT_SECURITY_POLICY : CONTENT_SECURITY_POLICY))
                        .referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.NO_REFERRER))
                        .permissionsPolicyHeader(permissions -> permissions.policy(PERMISSIONS_POLICY)))
                .authorizeHttpRequests(rules -> rules
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, "/", "/index.html", "/assets/**", "/actuator/health",
                                "/api/v1/setup", "/api/v1/auth/csrf", "/favicon.svg", "/theme.js", "/favicon-32.png", "/apple-touch-icon.png").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/setup", LOGIN).permitAll()
                        .requestMatchers("/actuator/**").denyAll()
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        .anyRequest().authenticated())
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint((request, response, failure) ->
                                errors.resolveException(request, response, null, new AuthenticationRequiredException()))
                        .accessDeniedHandler((request, response, failure) -> errors.resolveException(request, response, null,
                                failure instanceof CsrfException ? new CsrfValidationException() : new ForbiddenOperationException())))
                .requestCache(AbstractHttpConfigurer::disable)
                .formLogin(login -> login.loginPage("/").loginProcessingUrl(LOGIN)
                        .successHandler((request, response, auth) -> {
                            signIns.revoke(SignInCookie.read(request));
                            signInCookie.set(response, signIns.issue((AccountPrincipal) auth.getPrincipal()));
                            response.setStatus(204);
                            log.info("Signed in: account={} address={}", ((AccountPrincipal) auth.getPrincipal()).getId(), request.getRemoteAddr());
                        })
                        .failureHandler((request, response, failure) -> {
                            if (!(failure instanceof AuthenticationServiceException)) {
                                // The filter above only lets validated names through, so the name cannot forge log lines.
                                log.warn("Sign-in failed: username={} address={}",
                                        AuthAccounts.normalizeUsername(request.getParameter("username")), request.getRemoteAddr());
                            }
                            errors.resolveException(request, response, null, failure instanceof AuthenticationServiceException
                                    ? new UnexpectedServerException(failure) : new InvalidCredentialsException());
                        }))
                .logout(logout -> logout.logoutUrl("/api/v1/auth/logout").deleteCookies("JSESSIONID")
                        .addLogoutHandler((request, response, auth) -> {
                            signIns.revoke(SignInCookie.read(request));
                            signInCookie.clear(response);
                            // Older releases cached published downloads for a year. Purge those once per origin.
                            if (!"1".equals(request.getParameter("legacyCacheCleared"))) {
                                response.setHeader("Clear-Site-Data", "\"cache\"");
                            }
                        })
                        .logoutSuccessHandler((request, response, auth) -> {
                            if (auth != null && auth.getPrincipal() instanceof AccountPrincipal principal) {
                                log.info("Signed out: account={}", principal.getId());
                            }
                            response.setStatus(204);
                        }))
                .addFilterAfter(new SessionAccountFilter(accounts, signIns, signInCookie, errors), CsrfFilter.class)
                .addFilterBefore((request, response, chain) -> {
                    var httpRequest = (HttpServletRequest) request;
                    var httpResponse = (HttpServletResponse) response;
                    if (loginMatcher.matches(httpRequest)) {
                        if (!AuthAccounts.validUsername(request.getParameter("username"))
                                || !AuthAccounts.validLoginPassword(request.getParameter("password"))) {
                            errors.resolveException(httpRequest, httpResponse, null, new InvalidCredentialsException());
                            return;
                        }
                        var name = AuthAccounts.normalizeUsername(request.getParameter("username"));
                        if (!attempts.admit(name, request.getRemoteAddr())) {
                            log.warn("Sign-in throttled: username={} address={}", name, request.getRemoteAddr());
                            httpResponse.setHeader("Retry-After", Long.toString(LoginAttempts.WINDOW.toSeconds()));
                            errors.resolveException(httpRequest, httpResponse, null, new TooManyRequestsException());
                            return;
                        }
                    }
                    chain.doFilter(request, response);
                }, UsernamePasswordAuthenticationFilter.class)
                .build();
    }

    private static CsrfTokenRequestHandler draftUploadCsrf() {
        var upload = PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.PUT, DRAFT_UPLOAD);
        var delegate = new XorCsrfTokenRequestAttributeHandler();
        return new CsrfTokenRequestHandler() {
            @Override
            public void handle(HttpServletRequest request, HttpServletResponse response, Supplier<CsrfToken> token) {
                delegate.handle(request, response, token);
            }

            @Override
            public String resolveCsrfTokenValue(HttpServletRequest request, CsrfToken token) {
                // Parameter fallback would parse the multipart body before draft authorization.
                if (upload.matches(request) && request.getHeader(token.getHeaderName()) == null) {
                    return null;
                }
                return delegate.resolveCsrfTokenValue(request, token);
            }
        };
    }

}
