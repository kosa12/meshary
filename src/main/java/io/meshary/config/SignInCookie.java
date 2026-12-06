package io.meshary.config;

import io.meshary.service.PersistentSignIns;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;

/** The long-lived cookie that carries a persistent sign-in token. */
record SignInCookie(boolean secure, Duration ttl) {

    void set(HttpServletResponse response, String token) {
        write(response, token, ttl);
    }

    void clear(HttpServletResponse response) {
        write(response, "", Duration.ZERO);
    }

    static @Nullable String read(HttpServletRequest request) {
        var cookies = request.getCookies();
        if (cookies != null) {
            for (Cookie cookie : cookies) {
                if (PersistentSignIns.COOKIE.equals(cookie.getName())) {
                    return cookie.getValue();
                }
            }
        }
        return null;
    }

    private void write(HttpServletResponse response, String value, Duration age) {
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(PersistentSignIns.COOKIE, value).httpOnly(true)
                .secure(secure).sameSite("Lax").path("/").maxAge(age).build().toString());
    }
}
