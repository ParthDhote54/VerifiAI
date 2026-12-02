package com.verifiai.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.verifiai.common.ApiErrors;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Clock;
import java.util.Map;
import java.util.HashMap;
import java.util.Set;
import java.util.concurrent.Semaphore;

final class ApiWriteGuard extends OncePerRequestFilter {
    private record Budget(String name, int perMinute) { }

    private static final Set<String> WRITES = Set.of("POST", "PUT", "PATCH", "DELETE");
    private final Map<String, Integer> windows = new HashMap<>();
    private long currentMinute = Long.MIN_VALUE;
    private final Semaphore expensiveOperations;
    private final ObjectMapper mapper;
    private final Set<String> origins;
    private final boolean readOnly;
    private final Clock clock;

    ApiWriteGuard(ObjectMapper mapper, Set<String> origins, boolean readOnly, int concurrency) {
        this(mapper, origins, readOnly, concurrency, Clock.systemUTC());
    }

    ApiWriteGuard(ObjectMapper mapper, Set<String> origins, boolean readOnly, int concurrency, Clock clock) {
        this.mapper = mapper;
        this.origins = origins;
        this.readOnly = readOnly;
        this.clock = clock;
        expensiveOperations = new Semaphore(concurrency);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/v1/") || !WRITES.contains(request.getMethod());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String origin = request.getHeader("Origin");
        if ((origin != null && !origins.contains(origin)) || "cross-site".equals(request.getHeader("Sec-Fetch-Site"))) {
            reject(response, 403, "ORIGIN_FORBIDDEN", "Browser write requests require the configured application origin");
            return;
        }
        String path = request.getRequestURI();
        if (readOnly && !Set.of("/api/v1/auth/login", "/api/v1/auth/logout").contains(path)) {
            reject(response, 403, "DEMO_READ_ONLY", "Writes are disabled in read-only demonstration mode");
            return;
        }
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (Set.of("/api/v1/auth/login", "/api/v1/auth/register").contains(path)) {
            if (!consume("auth:" + request.getRemoteAddr(), 20) || !consume("auth:global", 100)) {
                reject(response, 429, "OPERATION_LIMIT", "Too many authentication attempts. Retry in the next minute");
                return;
            }
            bounded(request, response, chain);
            return;
        }
        Budget budget = budget(path);
        if (budget == null || authentication == null || authentication instanceof AnonymousAuthenticationToken || !authentication.isAuthenticated()) {
            chain.doFilter(request, response);
            return;
        }
        if (!consume(authentication.getName() + ":" + budget.name(), budget.perMinute())) {
            reject(response, 429, "OPERATION_LIMIT", "The request budget is exhausted. Retry in the next minute");
            return;
        }
        bounded(request, response, chain);
    }

    private synchronized boolean consume(String key, int limit) {
        long minute = clock.instant().getEpochSecond() / 60;
        if (currentMinute != minute) { windows.clear(); currentMinute = minute; }
        if (windows.size() >= 10_000 && !windows.containsKey(key)) return false;
        int next = Math.min(limit + 1, windows.getOrDefault(key, 0) + 1);
        windows.put(key, next);
        return next <= limit;
    }

    private void bounded(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        if (!expensiveOperations.tryAcquire()) {
            reject(response, 429, "OPERATION_LIMIT", "The service is busy. Retry shortly");
            return;
        }
        try {
            chain.doFilter(request, response);
        } finally {
            expensiveOperations.release();
        }
    }

    private Budget budget(String path) {
        if (path.equals("/api/v1/recommendations/runs")) return new Budget("recommendations", 60);
        if (path.equals("/api/v1/preferences/messages") || path.equals("/api/v1/preferences/preview") || path.equals("/api/v1/feedback")) return new Budget("interpretation", 24);
        if (path.startsWith("/api/v1/evaluations/")) return new Budget("evaluation", 600);
        if (path.equals("/api/v1/jobs/import")) return new Budget("imports", 80);
        return null;
    }

    private void reject(HttpServletResponse response, int status, String code, String message) throws IOException {
        response.setStatus(status);
        if (status == 429) response.setHeader("Retry-After", "60");
        response.setContentType("application/json");
        mapper.writeValue(response.getOutputStream(), ApiErrors.body(code, message));
    }
}
