package com.verifiai.integration;

import com.verifiai.common.ApiException;
import com.verifiai.common.RequestLimits;
import com.verifiai.config.Settings;
import com.verifiai.evaluation.EvaluationContracts;
import com.verifiai.preference.Preferences;
import jakarta.validation.Validator;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.util.HashSet;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
public class AiClient {
    private final RestClient http;
    private final Validator validator;
    private final RestClient readiness;

    public record RuntimeStatus(String status, String preferences, String embeddings) { }

    public AiClient(RestClient.Builder builder, Settings settings, Validator validator) {
        var probe = new SimpleClientHttpRequestFactory();
        probe.setConnectTimeout(1000);
        probe.setReadTimeout(1500);
        readiness = builder.clone().requestFactory(probe).baseUrl(settings.aiUrl().toString()).build();
        var client = HttpClient.newBuilder().connectTimeout(settings.connectTimeout()).followRedirects(HttpClient.Redirect.NEVER)
                .version(HttpClient.Version.HTTP_1_1).build();
        var factory = new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(settings.readTimeout());
        http = builder.requestFactory(factory).baseUrl(settings.aiUrl().toString())
                .defaultHeaders(headers -> headers.setBearerAuth(settings.aiToken())).build();
        this.validator = validator;
    }

    public RuntimeStatus runtimeStatus() { return readiness.get().uri("/ready").retrieve().body(RuntimeStatus.class); }

    public Preferences.Extraction extract(Preferences.ExtractionRequest request) {
        return verifiedExtraction(request, post("/preferences/extract", request, Preferences.Extraction.class));
    }

    public Preferences.Extraction extractForEvaluation(Preferences.ExtractionRequest request) {
        return verifiedExtraction(request, post("/evaluations/preferences/extract", request, Preferences.Extraction.class));
    }

    private Preferences.Extraction verifiedExtraction(Preferences.ExtractionRequest request, Preferences.Extraction result) {
        if (result.operations().stream().anyMatch(operation -> !request.message().contains(operation.evidence())
                || (operation.kind() != Preferences.Kind.CLARIFY && operation.rule() == null))) throw badResponse();
        return result;
    }

    public void index(AiContracts.IndexRequest request) {
        AiContracts.IndexResult result;
        try {
            result = post("/jobs/index", request, AiContracts.IndexResult.class);
        } catch (ApiException transientFailure) {
            if (!transientFailure.code().equals("AI_UNAVAILABLE")) throw transientFailure;
            result = post("/jobs/index", request, AiContracts.IndexResult.class);
        }
        if ((long) result.indexed() + result.cached() != request.jobs().size()) throw badResponse();
    }

    public AiContracts.SearchResult search(AiContracts.SearchRequest request) {
        var result = post("/jobs/search", request, AiContracts.SearchResult.class);
        if (result.mode() != request.mode() || result.ranked().size() > request.limit()) throw badResponse();
        var allowed = request.jobs().stream().collect(Collectors.toMap(item -> item.ref().id(), Function.identity()));
        var seen = new HashSet<AiContracts.JobRef>();
        double previousScore = Double.POSITIVE_INFINITY;
        for (var ranked : result.ranked()) {
            var source = allowed.get(ranked.ref().id());
            var parts = ranked.components();
            if (source == null || !source.ref().equals(ranked.ref()) || !seen.add(ranked.ref()) || ranked.score() > previousScore
                    || !Objects.equals(source.skillOverlap(), parts.skillOverlap())
                    || !Objects.equals(source.preferenceMatch(), parts.preferenceMatch())
                    || !Objects.equals(source.freshness(), parts.freshness())
                    || !Objects.equals(source.roleFit(), parts.roleFit())) throw badResponse();
            previousScore = ranked.score();
        }
        return result;
    }

    public EvaluationContracts.Report publishEvaluation(EvaluationContracts.Report report) {
        return post("/evaluations/runs", report, EvaluationContracts.Report.class);
    }

    public EvaluationContracts.Page evaluationHistory(int limit) {
        return retrieve(http.get().uri(builder -> builder.path("/internal/v1/evaluations/runs")
                .queryParam("limit", limit).build()), EvaluationContracts.Page.class, true);
    }

    public EvaluationContracts.Report evaluation(UUID id) {
        return retrieve(http.get().uri("/internal/v1/evaluations/runs/{id}", id), EvaluationContracts.Report.class, true);
    }

    private <T> T post(String path, Object body, Class<T> type) {
        return retrieve(http.post().uri("/internal/v1" + path).contentType(MediaType.APPLICATION_JSON).body(body), type, false);
    }

    private <T> T retrieve(RestClient.RequestHeadersSpec<?> call, Class<T> type, boolean allowNotFound) {
        try {
            String correlation = MDC.get("correlationId");
            if (correlation != null) call.header(RequestLimits.CORRELATION_HEADER, correlation);
            T response = call.retrieve().body(type);
            if (response == null || !validator.validate(response).isEmpty()) throw badResponse();
            return response;
        } catch (ResourceAccessException unavailable) {
            for (Throwable cause = unavailable; cause != null; cause = cause.getCause()) {
                if (cause instanceof HttpTimeoutException || cause instanceof java.util.concurrent.TimeoutException
                        || cause instanceof java.net.SocketTimeoutException) throw timedOut();
            }
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE", "AI service is unavailable");
        } catch (RestClientResponseException remote) {
            if (allowNotFound && remote.getStatusCode().value() == 404) throw ApiException.missing();
            if (type == EvaluationContracts.Report.class && remote.getStatusCode().value() == 422) {
                throw ApiException.invalid("Evaluation report does not match the synthetic report contract");
            }
            if (remote.getStatusCode().value() == 504) throw timedOut();
            if (remote.getStatusCode().value() == 503) {
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE", "AI service is unavailable");
            }
            throw badResponse();
        } catch (RestClientException malformed) {
            throw badResponse();
        }
    }

    private ApiException timedOut() { return new ApiException(HttpStatus.GATEWAY_TIMEOUT, "AI_TIMEOUT", "AI service timed out"); }
    private ApiException badResponse() { return new ApiException(HttpStatus.BAD_GATEWAY, "INVALID_AI_RESPONSE", "AI service returned an invalid response"); }
}
