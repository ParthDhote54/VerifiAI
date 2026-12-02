package com.verifiai.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.verifiai.common.ApiException;
import com.verifiai.config.Settings;
import com.verifiai.preference.Preferences;
import jakarta.validation.Validation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.web.client.RestClient;

import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.*;

class AiClientTest {
    private final AtomicReference<String> correlation = new AtomicReference<>();
    private final AtomicReference<String> authorization = new AtomicReference<>();
    private HttpServer stub;
    private final String token = "fixture-only-internal-auth-token";

    @BeforeEach void start() throws Exception {
        stub = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        stub.start();
    }

    @AfterEach void stop() { stub.stop(0); }

    @Test void propagatesAuthenticationAndBoundedCorrelation() throws Exception {
        route("/preferences/extract", 200, "{\"operations\":[],\"clarifications\":[\"Which city?\"]}", 0);
        try (var ignored = MDC.putCloseable("correlationId", "contract-test")) {
            assertThat(client(Duration.ofSeconds(3)).extract(request()).clarifications()).containsExactly("Which city?");
        }
        assertThat(correlation.get()).isEqualTo("contract-test");
        assertThat(authorization.get()).isEqualTo("Bearer " + token);
    }

    @Test void rejectsUnverifiableEvidenceBeforePersistence() {
        route("/preferences/extract", 200, """
                {"operations":[{"kind":"ADD","evidence":"invented text","rule":{"field":"LOCATION","strength":"PREFERRED","values":["pune"],"compensation":null}}],"clarifications":[]}
                """, 0);
        assertThatThrownBy(() -> client(Duration.ofSeconds(3)).extract(request()))
                .isInstanceOfSatisfying(ApiException.class, failure -> assertThat(failure.code()).isEqualTo("INVALID_AI_RESPONSE"));
    }

    @Test void doesNotRetryExtractionAfterATimeout() {
        var hits = route("/preferences/extract", 200, "{}", 900);
        AiClient client = client(Duration.ofMillis(300));
        assertThatThrownBy(() -> client.extract(request()))
                .isInstanceOfSatisfying(ApiException.class, failure -> assertThat(failure.code()).isEqualTo("AI_TIMEOUT"));
        assertThat(hits.get()).isOne();
    }

    @Test void rejectsAStaleJobHash() {
        var id = UUID.randomUUID();
        var hash = "a".repeat(64);
        route("/jobs/search", 200, """
                {"mode":"HYBRID","embeddingModel":"demo","retrievalMs":8,"ranked":[{"ref":{"id":"%s","contentHash":"%s"},"score":0.9,
                 "components":{"retrieval":0.9,"skillOverlap":0.0,"preferenceMatch":0.0,"freshness":0.0}}]}
                """.formatted(id, "b".repeat(64)), 0);
        var request = new AiContracts.SearchRequest(AiContracts.Mode.HYBRID, "backend", List.of(new AiContracts.SearchJob(new AiContracts.JobRef(id, hash), 0, 0, 0)), 1);
        assertThatThrownBy(() -> client(Duration.ofSeconds(3)).search(request))
                .isInstanceOfSatisfying(ApiException.class, failure -> assertThat(failure.code()).isEqualTo("INVALID_AI_RESPONSE"));
    }

    private AtomicInteger route(String path, int status, String body, long delay) {
        var hits = new AtomicInteger();
        stub.createContext("/internal/v1" + path, exchange -> {
            try (exchange) {
                hits.incrementAndGet();
                authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
                correlation.set(exchange.getRequestHeaders().getFirst("X-Correlation-ID"));
                exchange.getRequestBody().readAllBytes();
                if (delay > 0) Thread.sleep(delay);
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        return hits;
    }

    private Preferences.ExtractionRequest request() { return new Preferences.ExtractionRequest("Prefer Bengaluru", 0, List.of(), List.of()); }

    private AiClient client(Duration timeout) {
        var settings = new Settings(URI.create("http://127.0.0.1:" + stub.getAddress().getPort()), token,
                "fixture-candidate", "fixture-candidate2", "fixture-admin", timeout, Duration.ofSeconds(2), Duration.ofMinutes(1));
        var builder = RestClient.builder().messageConverters(converters -> {
            converters.removeIf(MappingJackson2HttpMessageConverter.class::isInstance);
            converters.add(new MappingJackson2HttpMessageConverter(new ObjectMapper()));
        });
        return new AiClient(builder, settings, Validation.buildDefaultValidatorFactory().getValidator());
    }
}
