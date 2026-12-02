package com.verifiai.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ApiWriteGuardTest {
    private static final String LOCAL = "http://localhost:5173";
    private static final String MESSAGE = "/api/v1/preferences/messages";

    @AfterEach void clearIdentity() { SecurityContextHolder.clearContext(); }

    @Test void checksBrowserOriginWithoutBlockingSameOriginOrCommandLine() throws Exception {
        var guard = guard(false);
        assertThat(request(guard, "POST", MESSAGE, "https://different.example").getStatus()).isEqualTo(403);
        assertThat(request(guard, "POST", MESSAGE, LOCAL).getStatus()).isEqualTo(204);
        assertThat(request(guard, "POST", MESSAGE, null).getStatus()).isEqualTo(204);
    }

    @Test void readOnlyBlocksWritesButPreservesReads() throws Exception {
        var guard = guard(true);
        assertThat(request(guard, "POST", MESSAGE, LOCAL).getContentAsString()).contains("DEMO_READ_ONLY");
        assertThat(request(guard, "DELETE", "/api/v1/candidates/me", LOCAL).getStatus()).isEqualTo(403);
        assertThat(request(guard, "GET", "/api/v1/preferences", LOCAL).getStatus()).isEqualTo(204);
    }

    @Test void sharedInterpretationBudgetIsPerIdentity() throws Exception {
        var guard = guard(false);
        authenticate("candidate");
        for (int count = 0; count < 24; count++) assertThat(request(guard, "POST", MESSAGE, LOCAL).getStatus()).isEqualTo(204);
        var rejected = request(guard, "POST", "/api/v1/feedback", LOCAL);
        assertThat(rejected.getStatus()).isEqualTo(429);
        assertThat(rejected.getHeader("Retry-After")).isEqualTo("60");
        authenticate("candidate2");
        assertThat(request(guard, "POST", MESSAGE, LOCAL).getStatus()).isEqualTo(204);
    }

    private ApiWriteGuard guard(boolean readOnly) {
        return new ApiWriteGuard(new ObjectMapper(), Set.of(LOCAL), readOnly, 1, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
    }

    private void authenticate(String user) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(user, null, List.of()));
    }

    private MockHttpServletResponse request(ApiWriteGuard filter, String method, String path, String origin) throws Exception {
        var request = new MockHttpServletRequest(method, path);
        if (origin != null) request.addHeader("Origin", origin);
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, (req, res) -> response.setStatus(204));
        return response;
    }
}
