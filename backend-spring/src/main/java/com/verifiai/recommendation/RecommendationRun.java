package com.verifiai.recommendation;

import com.verifiai.integration.AiContracts;
import com.verifiai.job.JobData;
import com.verifiai.preference.Preferences;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Entity
public class RecommendationRun {
    public enum Status { RUNNING, SUCCEEDED, FAILED }

    public record Snapshot(BigDecimal experienceYears, List<String> skills, List<Preferences.Rule> rules,
                           List<AiContracts.JobRef> jobs, Long candidateProfileVersion, String region, List<String> workAuthorizations,
                           Set<UUID> suppressedJobs, Integer requestedLimit, String validationVersion, String explanationVersion,
                           String preferenceModel, List<JobData.View> catalogue) {
        public Snapshot {
            suppressedJobs = suppressedJobs == null ? Set.of() : Set.copyOf(suppressedJobs);
        }

        public Eligibility.CandidateFacts candidateFacts() {
            return new Eligibility.CandidateFacts(experienceYears, skills, region, workAuthorizations);
        }
    }

    public record Recommendation(JobData.View job, Eligibility.Decision decision, AiContracts.Ranked ranking,
                                 DecisionExplanation.Explanation explanation, Integer preliminaryRank) {
        public Recommendation(JobData.View job, Eligibility.Decision decision, AiContracts.Ranked ranking) {
            this(job, decision, ranking, null, null);
        }
    }

    public record Result(String embeddingModel, long retrievalMs, List<Recommendation> accepted,
                         List<Recommendation> needsVerification, List<Recommendation> rejected,
                         List<AiContracts.Ranked> preliminaryRanked, String rankingProfile, Map<String, Double> rankingParameters) {
        public Result(String embeddingModel, long retrievalMs, List<Recommendation> accepted, List<Recommendation> needsVerification,
                      List<Recommendation> rejected, List<AiContracts.Ranked> preliminaryRanked) {
            this(embeddingModel, retrievalMs, accepted, needsVerification, rejected, preliminaryRanked, null, null);
        }
    }

    public record Context(Long candidateProfileVersion, Eligibility.CandidateFacts candidateSnapshot, String validationVersion,
                          String explanationVersion, AiContracts.Mode retrievalMode, Integer requestedLimit, Integer inputCount,
                          String embeddingModel, String rankingProfile, Map<String, Double> rankingParameters, String preferenceModel) { }
    public record View(UUID id, long preferenceVersion, Status status, AiContracts.Mode mode, Result result,
                       String errorCode, Instant createdAt, Instant finishedAt, Long elapsedMs, Context context) { }
    public record Summary(UUID id, long preferenceVersion, Status status, AiContracts.Mode mode,
                          String errorCode, Instant createdAt, Instant finishedAt, Long elapsedMs) { }

    public record Inspection(UUID runId, UUID candidateId, long preferenceVersion, Instant createdAt, Context context,
                             JobData.View job, Eligibility.Decision decision, AiContracts.Ranked ranking, Integer preliminaryRank,
                             Integer finalRank, DecisionExplanation.Explanation explanation) { }

    @Id private UUID id;
    private UUID candidateId;
    private long preferenceVersion;
    @Enumerated(EnumType.STRING) private Status status;
    @Enumerated(EnumType.STRING) private AiContracts.Mode mode;
    @JdbcTypeCode(SqlTypes.JSON) private Snapshot snapshot;
    @JdbcTypeCode(SqlTypes.JSON) private Result result;
    private String errorCode;
    @Version private Long rowVersion;
    private Instant createdAt;
    private Instant finishedAt;

    protected RecommendationRun() { }

    RecommendationRun(UUID candidateId, long version, AiContracts.Mode mode, Snapshot snapshot) {
        id = UUID.randomUUID();
        this.candidateId = candidateId;
        preferenceVersion = version;
        this.mode = mode;
        this.snapshot = snapshot;
        status = Status.RUNNING;
        createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    void finish(Result result, String error) {
        if (status != Status.RUNNING) return;
        this.result = result;
        errorCode = error;
        status = error == null ? Status.SUCCEEDED : Status.FAILED;
        // PostgreSQL timestamp precision is microseconds. Keep POST and archived GET identical.
        finishedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    UUID id() { return id; }
    UUID candidateId() { return candidateId; }
    Snapshot snapshot() { return snapshot; }
    Instant createdAt() { return createdAt; }
    Status status() { return status; }

    View view() {
        return new View(id, preferenceVersion, status, mode, result, errorCode, createdAt, finishedAt,
                elapsedMs(createdAt, finishedAt), context());
    }

    static Long elapsedMs(Instant started, Instant finished) {
        return finished == null ? null : java.time.Duration.between(started, finished).toMillis();
    }

    private Context context() {
        return new Context(snapshot.candidateProfileVersion(), snapshot.candidateFacts(), snapshot.validationVersion(),
                snapshot.explanationVersion(), mode, snapshot.requestedLimit(), snapshot.jobs().size(),
                result == null ? null : result.embeddingModel(), result == null ? null : result.rankingProfile(),
                result == null ? null : result.rankingParameters(), snapshot.preferenceModel());
    }
}
