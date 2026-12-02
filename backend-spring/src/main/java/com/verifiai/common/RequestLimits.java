package com.verifiai.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.UUID;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestLimits extends OncePerRequestFilter {
    public static final String CORRELATION_HEADER = "X-Correlation-ID";
    private static final int MAX_BODY = 2 * 1024 * 1024;
    private final ObjectMapper mapper;

    public RequestLimits(ObjectMapper mapper) { this.mapper = mapper; }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var correlation = request.getHeader(CORRELATION_HEADER);
        if (correlation == null || !correlation.matches("[A-Za-z0-9._-]{1,64}")) correlation = UUID.randomUUID().toString();
        response.setHeader(CORRELATION_HEADER, correlation);
        long start = System.nanoTime();
        try (var ignored = MDC.putCloseable("correlationId", correlation)) {
            if (request.getRequestURI().startsWith("/api/") && (request.getMethod().equals("POST") || request.getMethod().equals("PUT"))) {
                // Avoid buffering a request with a declared oversized body, including pre-authentication traffic.
                if (request.getContentLengthLong() > MAX_BODY) {
                    tooLarge(response);
                    return;
                }
                byte[] bytes = request.getInputStream().readNBytes(MAX_BODY + 1);
                if (bytes.length > MAX_BODY) {
                    tooLarge(response);
                    return;
                }
                request = new HttpServletRequestWrapper(request) {
                    @Override public ServletInputStream getInputStream() {
                        var input = new ByteArrayInputStream(bytes);
                        return new ServletInputStream() {
                            @Override public int read() { return input.read(); }
                            @Override public int read(byte[] data, int offset, int length) { return input.read(data, offset, length); }
                            @Override public boolean isFinished() { return input.available() == 0; }
                            @Override public boolean isReady() { return true; }
                            @Override public void setReadListener(ReadListener listener) { throw new UnsupportedOperationException("Synchronous request"); }
                        };
                    }
                };
            }
            chain.doFilter(request, response);
        } finally {
            if (request.getRequestURI().startsWith("/api/")) {
                try (var ignored = MDC.putCloseable("correlationId", correlation)) {
                    LoggerFactory.getLogger(RequestLimits.class).info("request method={} status={} elapsedMs={}",
                            request.getMethod(), response.getStatus(), (System.nanoTime() - start) / 1_000_000);
                }
            }
        }
    }

    private void tooLarge(HttpServletResponse response) throws IOException {
        response.setStatus(413);
        response.setContentType("application/json");
        mapper.writeValue(response.getOutputStream(), ApiErrors.body("PAYLOAD_TOO_LARGE", "Request exceeds 2 MiB"));
    }
}
