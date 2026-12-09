package com.veriledger.redis;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.veriledger.common.exception.ApiError;
import com.veriledger.identity.security.UserPrincipal;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Set;
import java.util.regex.Pattern;

@Component
public class ApiRateLimitFilter extends OncePerRequestFilter {

    private static final Pattern PROOF_GENERATION_PATTERN =
            Pattern.compile("^/api/v1/proofs/snapshots/[^/]+/(generate|generate-async)$");
    private static final Pattern PROOF_VERIFICATION_PATTERN =
            Pattern.compile("^/api/v1/proofs/[^/]+/verify$");
    private static final Pattern TRANSACTIONS_MUTATION_PATTERN =
            Pattern.compile("^/api/v1/transactions/(deposit|withdraw|transfer)$");

    private final RedisRateLimiterService rateLimiterService;
    private final RateLimitProperties properties;
    private final ObjectMapper objectMapper;

    public ApiRateLimitFilter(
            RedisRateLimiterService rateLimiterService,
            RateLimitProperties properties,
            ObjectMapper objectMapper) {
        this.rateLimiterService = rateLimiterService;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        if (!properties.isEnabled() || !HttpMethod.POST.matches(request.getMethod())) {
            filterChain.doFilter(request, response);
            return;
        }

        String path = resolvePath(request);
        RedisRateLimiterService.RateLimitDecision decision = evaluatePolicy(request, path);
        if (decision == null) {
            filterChain.doFilter(request, response);
            return;
        }

        response.setHeader("X-RateLimit-Limit", String.valueOf(decision.limit()));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(decision.remaining()));

        if (!decision.allowed()) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setHeader("Retry-After", String.valueOf(Math.max(1L, decision.retryAfterSeconds())));
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            ApiError body = ApiError.of(
                    HttpStatus.TOO_MANY_REQUESTS.value(),
                    "Too Many Requests",
                    "Too many requests. Please wait before retrying.",
                    path
            );
            objectMapper.writeValue(response.getWriter(), body);
            return;
        }

        filterChain.doFilter(request, response);
    }

    private RedisRateLimiterService.RateLimitDecision evaluatePolicy(HttpServletRequest request, String path) {
        if ("/api/v1/auth/login".equals(path)) {
            return rateLimiterService.checkLimit(
                    "login",
                    resolveClientIp(request),
                    properties.getLoginMaxRequests(),
                    properties.getLoginWindowSeconds()
            );
        }
        if ("/api/v1/auth/register".equals(path)) {
            return rateLimiterService.checkLimit(
                    "register",
                    resolveClientIp(request),
                    properties.getRegisterMaxRequests(),
                    properties.getRegisterWindowSeconds()
            );
        }
        if ("/api/v1/auth/activate".equals(path)) {
            return rateLimiterService.checkLimit(
                    "activate",
                    resolveClientIp(request),
                    properties.getActivateMaxRequests(),
                    properties.getActivateWindowSeconds()
            );
        }
        if ("/api/v1/auth/change-password".equals(path)) {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            String id = (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof UserPrincipal principal)
                    ? principal.getId().toString()
                    : resolveClientIp(request);
            return rateLimiterService.checkLimit(
                    "change-password",
                    id,
                    properties.getChangePasswordMaxRequests(),
                    properties.getChangePasswordWindowSeconds()
            );
        }
        if (TRANSACTIONS_MUTATION_PATTERN.matcher(path).matches()) {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof UserPrincipal principal) {
                return rateLimiterService.checkLimit(
                        "transactions",
                        principal.getId().toString(),
                        properties.getTransactionsMaxRequests(),
                        properties.getTransactionsWindowSeconds()
                );
            }
            return null;
        }
        if ("/api/v1/proofs/verify-independent".equals(path) || PROOF_VERIFICATION_PATTERN.matcher(path).matches()) {
            return rateLimiterService.checkLimit(
                    "proof-verification",
                    resolveClientIp(request),
                    properties.getProofVerificationMaxRequests(),
                    properties.getProofVerificationWindowSeconds()
            );
        }
        if (PROOF_GENERATION_PATTERN.matcher(path).matches()) {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof UserPrincipal principal) {
                return rateLimiterService.checkLimit(
                        "proof-generation",
                        principal.getId().toString(),
                        properties.getProofGenerationMaxRequests(),
                        properties.getProofGenerationWindowSeconds()
                );
            }
            return null;
        }
        return null;
    }

    private String resolveClientIp(HttpServletRequest request) {
        String remoteAddr = normalizeIp(request.getRemoteAddr());
        Set<String> trustedProxies = properties.getTrustedProxySet();
        if (trustedProxies.contains(remoteAddr)) {
            String forwarded = request.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                // Walk right-to-left skipping trusted proxies so clients cannot spoof left-most entries
                String[] parts = forwarded.split(",");
                for (int i = parts.length - 1; i >= 0; i--) {
                    String candidate = normalizeIp(parts[i]);
                    if (!isSafeIpToken(candidate)) {
                        continue;
                    }
                    if (!trustedProxies.contains(candidate)) {
                        return candidate;
                    }
                }
            }
        }
        return remoteAddr.isEmpty() ? "unknown" : remoteAddr;
    }

    private String normalizeIp(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim();
    }

    private boolean isSafeIpToken(String token) {
        if (token.isEmpty() || token.length() > 64) {
            return false;
        }
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            boolean allowed = (c >= '0' && c <= '9')
                    || (c >= 'a' && c <= 'f')
                    || (c >= 'A' && c <= 'F')
                    || c == '.'
                    || c == ':';
            if (!allowed) {
                return false;
            }
        }
        return true;
    }

    private String resolvePath(HttpServletRequest request) {
        String servletPath = request.getServletPath();
        if (servletPath != null && !servletPath.isBlank()) {
            return servletPath;
        }
        return request.getRequestURI();
    }
}
