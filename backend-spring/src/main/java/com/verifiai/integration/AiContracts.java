package com.verifiai.integration;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class AiContracts {
    private AiContracts() { }

    public enum Mode { KEYWORD, SEMANTIC, HYBRID, HYBRID_IMPROVED }
    public record JobRef(@NotNull UUID id, @NotNull @Pattern(regexp = "[a-f0-9]{64}") String contentHash) { }
    public record Document(UUID id, String contentHash, String text) { }
    public record IndexRequest(List<Document> jobs) { }
    public record IndexResult(@NotNull @PositiveOrZero Integer indexed, @NotNull @PositiveOrZero Integer cached) { }
    public record SearchJob(JobRef ref, double skillOverlap, double preferenceMatch, double freshness, Double roleFit) {
        public SearchJob(JobRef ref, double skillOverlap, double preferenceMatch, double freshness) {
            this(ref, skillOverlap, preferenceMatch, freshness, null);
        }
    }
    public record SearchRequest(Mode mode, String query, List<SearchJob> jobs, int limit) { }
    public record Components(@NotNull @DecimalMin("0") @DecimalMax("1") Double retrieval,
                             @NotNull @DecimalMin("0") @DecimalMax("1") Double skillOverlap,
                             @NotNull @DecimalMin("0") @DecimalMax("1") Double preferenceMatch,
                             @NotNull @DecimalMin("0") @DecimalMax("1") Double freshness,
                             @DecimalMin("0") @DecimalMax("1") Double roleFit) {
        public Components(Double retrieval, Double skillOverlap, Double preferenceMatch, Double freshness) {
            this(retrieval, skillOverlap, preferenceMatch, freshness, null);
        }
    }
    public record Ranked(@NotNull @Valid JobRef ref, @NotNull @DecimalMin("0") @DecimalMax("1") Double score,
                         @NotNull @Valid Components components) { }
    public record SearchResult(@NotNull Mode mode, @NotBlank @Size(max = 160) String embeddingModel,
                               @NotNull @PositiveOrZero Long retrievalMs,
                               @NotNull @Size(max = 100) List<@NotNull @Valid Ranked> ranked,
                               @Size(max = 100) String rankingProfile,
                               @Size(max = 12) Map<String, Double> rankingParameters) {
        public SearchResult(Mode mode, String embeddingModel, Long retrievalMs, List<Ranked> ranked) {
            this(mode, embeddingModel, retrievalMs, ranked, null, null);
        }
    }
}
