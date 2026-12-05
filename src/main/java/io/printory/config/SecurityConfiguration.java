package io.printory.config;

import io.printory.exception.AuthenticationRequiredException;
import io.printory.exception.CsrfValidationException;
import io.printory.exception.ForbiddenOperationException;
import io.printory.exception.InvalidCredentialsException;
import io.printory.exception.TooManyRequestsException;
import io.printory.exception.UnexpectedServerException;
import io.printory.service.AuthAccounts;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.function.Supplier;

import org.springframework.beans.factory.annotation.Qualifier;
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
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.servlet.HandlerExceptionResolver;

@Configuration(proxyBeanMethods = false)
class SecurityConfiguration {

    private static final String LOGIN = "/api/v1/auth/login";
    private static final String DRAFT_UPLOAD = "/api/v1/models/{model}/drafts/{draft}/files/{file}";

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http, AuthAccounts accounts,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver errors) {
        var loginMatcher = PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, LOGIN);
        var attempts = new LoginAttempts(System::nanoTime);

        return http
                .csrf(csrf -> csrf.csrfTokenRequestHandler(draftUploadCsrf()))
                .authorizeHttpRequests(rules -> rules
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, "/", "/index.html", "/assets/**", "/actuator/health",
                                "/api/v1/setup", "/api/v1/auth/csrf").permitAll()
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
                        .successHandler((request, response, auth) -> response.setStatus(204))
                        .failureHandler((request, response, failure) -> errors.resolveException(request, response, null,
                                failure instanceof AuthenticationServiceException
                                        ? new UnexpectedServerException(failure) : new InvalidCredentialsException())))
                .logout(logout -> logout.logoutUrl("/api/v1/auth/logout").deleteCookies("JSESSIONID")
                        .logoutSuccessHandler((request, response, auth) -> response.setStatus(204)))
                .addFilterAfter(new SessionAccountFilter(accounts, errors), CsrfFilter.class)
                .addFilterBefore((request, response, chain) -> {
                    var httpRequest = (HttpServletRequest) request;
                    var httpResponse = (HttpServletResponse) response;
                    if (loginMatcher.matches(httpRequest)) {
                        if (!AuthAccounts.validUsername(request.getParameter("username"))
                                || !AuthAccounts.validLoginPassword(request.getParameter("password"))) {
                            errors.resolveException(httpRequest, httpResponse, null, new InvalidCredentialsException());
                            return;
                        }
                        if (!attempts.admit(AuthAccounts.normalizeUsername(request.getParameter("username")))) {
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
