package com.verifiai.evaluation;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class EvaluationContracts {
    private EvaluationContracts() { }

    public enum Configuration { KEYWORD, SEMANTIC, HYBRID, HYBRID_IMPROVED, VALIDATED }
    public enum Category { RANKING, EXTRACTION, EVOLUTION, DECISION, EVIDENCE, FAIRNESS, DUPLICATE }
    public enum Status { SUCCEEDED, REGRESSION, PARTIAL, FAILED }
    public enum CaseOutcome { PASS, FAIL, ERROR, MEASURED }

    public record Metrics(@NotNull Configuration configuration, Double precisionAtK, Double precisionReturned,
                          Double recallAtK, Double ndcgAtK, Double mrr, Double coverage, Double relevantCoverage,
                          Double emptyResultRate, Double hardViolationRate, Double unsupportedClaimRate,
                          Double medianLatencyMs, Double p95LatencyMs, Double medianRetrievalMs, Double p95RetrievalMs,
                          @NotNull @DecimalMin("0") @DecimalMax("1") Double errorRate) { }

    public record Case(@NotBlank @Size(max = 100) String id, @NotNull Category category, Configuration configuration,
                       @NotNull CaseOutcome outcome, @NotNull @Size(max = 400) String expected, @NotNull @Size(max = 400) String actual) { }
    public record Finding(String id, Category category, String message, Configuration configuration) { }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Report(UUID id, @NotBlank @Size(max = 100) String datasetVersion,
                         @NotBlank @Pattern(regexp = "[a-f0-9]{64}") String datasetDigest,
                         @NotNull @Pattern(regexp = "synthetic") String datasetType,
                         @NotBlank @Size(max = 32) String metricVersion, @NotBlank @Size(max = 20) String split,
                         @NotBlank @Size(max = 54) String codeVersion,
                         @NotNull Instant startedAt, @NotNull Instant completedAt, @NotNull Status status,
                         @Min(1) @Max(1000) int scenarioCount, @Min(1) @Max(20) int k, @Min(1) @Max(10) int repeats,
                         boolean warmup, @NotBlank @Size(max = 160) String embeddingModel,
                         @NotNull @Size(max = 5) Map<Configuration, String> rankingProfiles,
                         @NotNull @Size(max = 5) Map<Configuration, Map<String, Double>> rankingParameters,
                         @NotNull @Size(max = 5) List<@NotNull @Valid Metrics> metrics,
                         @NotNull @Size(max = 40) Map<String, Double> auxiliary,
                         @Size(max = 100) List<Finding> failures, @Size(max = 100) List<Finding> regressions,
                         @Size(max = 1200) List<@NotNull @Valid Case> cases) { }

    public record Page(@NotNull @Size(max = 20) List<@NotNull @Valid Report> items) { }
}
