package dev.querymind.gateway.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import dev.querymind.gateway.GatewayProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Only callers that know the shared secret get in. Everything except the health check needs it. */
@Component
class ApiTokenFilter extends OncePerRequestFilter {

    private final byte[] expected;

    ApiTokenFilter(GatewayProperties properties) {
        expected = ("Bearer " + properties.apiToken()).getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain next) throws ServletException, IOException {
        String sent = request.getHeader("Authorization");
        boolean healthCheck = request.getRequestURI().equals("/actuator/health");
        if (healthCheck || sent != null
                && MessageDigest.isEqual(expected, sent.getBytes(StandardCharsets.UTF_8))) {
            next.doFilter(request, response);
        } else {
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED);
        }
    }
}
