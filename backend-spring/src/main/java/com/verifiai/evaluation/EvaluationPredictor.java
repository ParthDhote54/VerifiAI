package com.verifiai.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.verifiai.common.ApiException;
import com.verifiai.common.Text;
import com.verifiai.integration.AiClient;
import com.verifiai.integration.AiContracts;
import com.verifiai.integration.AiContracts.JobRef;
import com.verifiai.job.JobData;
import com.verifiai.job.Jobs;
import com.verifiai.preference.Preferences;
import com.verifiai.preference.Preferences.Rule;
import com.verifiai.recommendation.DecisionExplanation;
import com.verifiai.recommendation.Eligibility;
import com.verifiai.recommendation.RecommendationSignals;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.Semaphore;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.verifiai.evaluation.EvaluationContracts.Configuration;

/** Replays synthetic snapshots against the same search and validation services as candidate requests. */
@Service
public class EvaluationPredictor {
    private final Jobs catalogue;
    private final Eligibility eligibility;
    private final DecisionExplanation explanations;
    private final ObjectMapper mapper;
    private final AiClient ai;
    private final Semaphore permits = new Semaphore(2);

    public EvaluationPredictor(Jobs catalogue, Eligibility eligibility, AiClient ai, DecisionExplanation explanations, ObjectMapper mapper) {
        this.catalogue = catalogue;
        this.eligibility = eligibility;
        this.ai = ai;
        this.explanations = explanations;
        this.mapper = mapper;
    }

    public record Input(@NotEmpty @Size(max = 1000) List<@NotNull @Valid JobRef> catalogue,
                        @Size(max = 80) String syntheticDisplayName,
                        @DecimalMin("0") @DecimalMax("60") BigDecimal experienceYears,
                        @NotNull @Size(max = 40) List<@NotBlank @Size(max = 50) String> skills,
                        @Pattern(regexp = "[a-zA-Z]{2}") String region,
                        @Size(max = 16) List<@NotNull @Pattern(regexp = "[a-zA-Z]{2}") String> workAuthorizations,
                        @NotNull @Size(max = 40) List<@NotNull @Valid Rule> rules,
                        @NotNull Instant asOf, @Min(1) @Max(20) int k,
                        @NotNull @Size(max = 5) Set<@NotNull Configuration> configurations,
                        @NotNull @Size(max = 1000) Set<@NotBlank @Size(max = 160) String> inspectionKeys,
                        @Size(max = 8) List<JobData.@NotNull @Valid Input> decisionFixtures) { }

    public record Ranking(Configuration configuration, String embeddingModel, String rankingProfile,
                          Map<String, Double> rankingParameters, List<String> jobs, long retrievalMs, long latencyMs) { }
    public record Trace(Eligibility.Outcome decision, List<String> reasonCodes, int claims, int unsupportedClaims,
                        boolean deterministicEvidence, boolean tamperedEvidenceRejected) { }
    public record Prediction(List<Ranking> rankings, Map<String, Trace> decisions) { }

    public record PreferenceInput(@NotBlank @Size(max = 3000) String message,
                                  @NotNull @Size(max = 40) List<@NotNull @Valid Rule> rules,
                                  @PositiveOrZero long version) { }
    public record PreferencePrediction(Preferences.Extraction extraction, List<Preferences.Rule> rules) { }

    public PreferencePrediction preferences(PreferenceInput input) {
        return bounded(() -> {
            var extraction = ai.extractForEvaluation(new Preferences.ExtractionRequest(input.message(), input.version(), input.rules(), List.of()));
            var effective = extraction.clarifications().isEmpty() ? Preferences.apply(input.rules(), extraction.operations()) : input.rules();
            return new PreferencePrediction(extraction, effective);
        });
    }

    public Prediction predict(Input input) { return bounded(() -> replay(input)); }

    private Prediction replay(Input input) {
        var expected = new LinkedHashMap<UUID, AiContracts.JobRef>();
        for (var ref : input.catalogue()) if (expected.putIfAbsent(ref.id(), ref) != null) throw ApiException.invalid("Evaluation catalogue IDs must be distinct");
        var found = catalogue.findAllById(expected.keySet()).stream().map(entry -> entry.view()).toList();
        if (found.size() != expected.size() || found.stream().anyMatch(job -> !RecommendationSignals.ref(job).equals(expected.get(job.id())))) {
            throw ApiException.conflict("Evaluation catalogue changed. Refresh the frozen synthetic snapshot");
        }
        if (found.stream().anyMatch(job -> !job.details().source().synthetic())) throw ApiException.invalid("Evaluation accepts synthetic jobs only");
        var byKey = new LinkedHashMap<String, JobData.View>();
        found.stream().sorted(Comparator.comparing(EvaluationPredictor::key).thenComparing(JobData.View::id)).forEach(job -> {
            if (byKey.putIfAbsent(key(job), job) != null) throw ApiException.conflict("Synthetic source keys must be distinct");
        });
        if (input.decisionFixtures() != null && !input.decisionFixtures().isEmpty()) {
            if (!input.configurations().isEmpty()) throw ApiException.invalid("Inline fixtures are available only for decision checks");
            for (var fixture : input.decisionFixtures()) {
                if (!Boolean.TRUE.equals(fixture.synthetic())) throw ApiException.invalid("Only synthetic fixtures may be evaluated");
                var normalized = JobData.normalize(fixture);
                var fingerprint = hash(mapper.valueToTree(normalized).toString());
                var view = new JobData.View(UUID.nameUUIDFromBytes(fingerprint.getBytes(StandardCharsets.UTF_8)), fingerprint,
                        normalized, input.asOf(), input.asOf());
                if (byKey.putIfAbsent(key(view), view) != null) throw ApiException.conflict("Synthetic source keys must be distinct");
            }
        }
        if (!byKey.keySet().containsAll(input.inspectionKeys())) throw ApiException.invalid("An inspection job is not in the frozen catalogue");
        var skills = Text.skills(input.skills());
        var candidate = new Eligibility.CandidateFacts(input.experienceYears(), skills,
                input.region() == null ? null : input.region().toUpperCase(Locale.ROOT),
                input.workAuthorizations() == null ? null : input.workAuthorizations().stream().map(region -> region.toUpperCase(Locale.ROOT)).toList());
        var rules = Preferences.apply(List.of(), input.rules().stream()
                .map(rule -> new Preferences.Operation(Preferences.Kind.ADD, rule, "Synthetic case fixture")).toList());
        var verdicts = byKey.values().stream().collect(Collectors.toMap(JobData.View::id,
                job -> eligibility.validate(candidate, rules, job.details().facts(), input.asOf())));
        var pool = byKey.values().stream().filter(job -> verdicts.get(job.id()).outcome() != Eligibility.Outcome.REJECTED).toList();
        var rankings = rankings(input, pool, verdicts, rules, skills);
        var inspection = new LinkedHashSet<>(input.inspectionKeys());
        rankings.forEach(ranking -> inspection.addAll(ranking.jobs()));
        var traces = new LinkedHashMap<String, Trace>();
        for (var key : inspection) {
            var job = byKey.get(key);
            traces.put(key, trace(job, candidate, verdicts.get(job.id()), input.inspectionKeys().contains(key)));
        }
        return new Prediction(rankings, traces);
    }

    private Trace trace(JobData.View job, Eligibility.CandidateFacts candidate, Eligibility.Decision decision, boolean probe) {
        var explanation = explanations.generate(job, candidate, decision);
        long unsupported = explanation.claims().stream().filter(claim -> claim.evidence().isEmpty()
                || claim.evidence().stream().anyMatch(reference -> !verifyReference(job, reference))).count();
        boolean deterministic = explanations.verify(job, candidate, decision, explanation);
        boolean rejected = false;
        if (probe && !explanation.claims().isEmpty()) {
            var claims = new ArrayList<>(explanation.claims());
            var claim = claims.getFirst();
            var references = new ArrayList<>(claim.evidence());
            if (!references.isEmpty()) {
                var original = references.getFirst();
                references.set(0, new DecisionExplanation.EvidenceReference(original.field(), original.value(), original.jobId(),
                        original.source(), original.sourceId(), "unrecorded-version", original.verificationStatus()));
            }
            claims.set(0, new DecisionExplanation.Claim(claim.id(), claim.type(), claim.text() + " Fabricated salary.",
                    claim.jobField(), claim.preferenceField(), references));
            var proposed = new DecisionExplanation.Explanation(explanation.version(), explanation.summary(), claims);
            rejected = !explanations.verify(job, candidate, decision, proposed);
        }
        return new Trace(decision.outcome(), decision.reasons().stream().map(Eligibility.Reason::code).toList(),
                explanation.claims().size(), Math.toIntExact(unsupported), deterministic, rejected);
    }

    private boolean verifyReference(JobData.View job, DecisionExplanation.EvidenceReference reference) {
        var source = job.details().source();
        if (!reference.jobId().equals(job.id()) || !reference.source().equals(source.name()) || !reference.sourceId().equals(source.externalId())
                || !reference.sourceVersion().equals(job.contentHash() + "@" + job.updatedAt())) return false;
        JsonNode facts = mapper.valueToTree(job.details().facts());
        JsonNode fact = facts.has(reference.field()) ? facts.path(reference.field()) : facts.path("conditions").path(reference.field());
        boolean unknown = fact.isMissingNode() || fact.isNull();
        if (reference.verificationStatus() == DecisionExplanation.Verification.FIELD_MISSING) return unknown && reference.value().isNull();
        if (reference.verificationStatus() == DecisionExplanation.Verification.FIELD_DISPUTED
                && !Eligibility.disputed(job.details().facts(), reference.field())) return false;
        if (unknown) return reference.verificationStatus() == DecisionExplanation.Verification.FIELD_DISPUTED && reference.value().isNull();
        return fact.equals((first, second) -> first.isNumber() && second.isNumber()
                ? first.decimalValue().compareTo(second.decimalValue()) : first.equals(second) ? 0 : 1, reference.value());
    }

    private List<Ranking> rankings(Input input, List<JobData.View> pool, Map<UUID, Eligibility.Decision> verdicts,
                                   List<Preferences.Rule> rules, List<String> skills) {
        if (input.configurations().isEmpty()) return List.of();
        long started = System.nanoTime();
        var documents = pool.stream().map(RecommendationSignals::document).toList();
        for (int offset = 0; offset < documents.size(); offset += 50) {
            ai.index(new AiContracts.IndexRequest(documents.subList(offset, Math.min(offset + 50, documents.size()))));
        }
        long indexingMs = elapsed(started);
        var jobs = pool.stream().collect(Collectors.toMap(JobData.View::id, Function.identity()));
        var query = RecommendationSignals.query(rules, skills);
        var measured = new EnumMap<AiContracts.Mode, AiContracts.SearchResult>(AiContracts.Mode.class);
        var timings = new EnumMap<AiContracts.Mode, Long>(AiContracts.Mode.class);
        var output = new ArrayList<Ranking>();
        for (var configuration : Configuration.values()) {
            if (!input.configurations().contains(configuration)) continue;
            var mode = configuration == Configuration.VALIDATED ? AiContracts.Mode.HYBRID_IMPROVED : AiContracts.Mode.valueOf(configuration.name());
            boolean validated = configuration == Configuration.VALIDATED;
            var result = measured.computeIfAbsent(mode, requested -> {
                long searchStarted = System.nanoTime();
                var searchJobs = pool.stream().map(job -> RecommendationSignals.job(eligibility, skills, rules, job,
                        input.asOf(), mode == AiContracts.Mode.HYBRID_IMPROVED)).toList();
                var resultForMode = ai.search(new AiContracts.SearchRequest(requested, query, searchJobs,
                        Math.clamp(searchJobs.size(), 1, 100)));
                timings.put(mode, indexingMs + elapsed(searchStarted));
                return resultForMode;
            });
            var keys = result.ranked().stream().filter(row -> !validated || verdicts.get(row.ref().id()).outcome() == Eligibility.Outcome.ACCEPTED)
                    .limit(input.k()).map(row -> key(jobs.get(row.ref().id()))).toList();
            output.add(new Ranking(configuration, result.embeddingModel(), result.rankingProfile(), result.rankingParameters(), keys,
                    result.retrievalMs(), timings.get(mode)));
        }
        return output;
    }

    private <T> T bounded(java.util.function.Supplier<T> action) {
        if (!permits.tryAcquire()) throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "EVALUATION_BUSY", "Two evaluations are already running");
        try { return action.get(); }
        finally { permits.release(); }
    }

    private static String key(JobData.View job) { return job.details().source().externalId(); }
    private static long elapsed(long start) { return (System.nanoTime() - start) / 1_000_000; }

    private static String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
