package io.meshary.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;

import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * One line per API request, and a request id that every log line of that request carries. Runs before Spring Security, so
 * refused requests are seen too. The query string is left out: it holds what people search for.
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class RequestLog extends OncePerRequestFilter {

    private static final long SLOW_MILLIS = 1000;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response, @NonNull FilterChain chain)
            throws ServletException, IOException {
        var id = UUID.randomUUID().toString().substring(0, 8);
        var started = System.nanoTime();
        MDC.put("request", id);
        response.setHeader("X-Request-Id", id);
        var completed = false;
        try {
            chain.doFilter(request, response);
            completed = true;
        } finally {
            var millis = (System.nanoTime() - started) / 1_000_000;
            var status = completed ? response.getStatus() : 500;
            // Successful reads are frequent (the pages poll), so they are only logged at debug unless they are slow.
            var quiet = status < 400 && millis < SLOW_MILLIS && ("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod()));
            var level = status >= 500 ? log.atError() : quiet ? log.atDebug() : log.atInfo();
            level.log("{} {} -> {} in {} ms account={}", request.getMethod(), request.getRequestURI(), status, millis,
                    MDC.get("account") == null ? "-" : MDC.get("account"));
            MDC.clear();
        }
    }
}
