package com.verifiai.feedback;

import com.verifiai.preference.Preferences;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "candidate_feedback")
public class Feedback {
    public enum Category {
        INTERESTED, NOT_INTERESTED, IRRELEVANT_ROLE, INSUFFICIENT_COMPENSATION, INCORRECT_LOCATION,
        INCORRECT_EXPERIENCE, UNWANTED_COMPANY, UNWANTED_COMPANY_CATEGORY, INCORRECT_EXPLANATION,
        DUPLICATE, EXPIRED, OTHER
    }
    public enum Scope { JOB, PREFERENCE }

    @Id private UUID id;
    private UUID candidateId;
    private UUID runId;
    private UUID jobId;
    private String jobContentHash;
    private UUID idempotencyKey;
    @Enumerated(EnumType.STRING) private Category category;
    @Enumerated(EnumType.STRING) private Scope scope;
    private String note;
    private Long requestedVersion;
    private long preferenceVersion;
    @JdbcTypeCode(SqlTypes.JSON) private Preferences.State preferenceState;
    private Instant createdAt;
    private Instant withdrawnAt;
    @Version private Integer rowVersion;

    protected Feedback() { }

    Feedback(UUID candidateId, FeedbackApi.Submission input, String jobContentHash, long preferenceVersion, Preferences.State state) {
        id = UUID.randomUUID();
        this.candidateId = candidateId;
        runId = input.runId();
        jobId = input.jobId();
        this.jobContentHash = jobContentHash;
        idempotencyKey = input.idempotencyKey();
        category = input.category();
        scope = input.scope();
        note = input.note();
        requestedVersion = input.expectedPreferenceVersion();
        this.preferenceVersion = preferenceVersion;
        preferenceState = state;
        createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    boolean matches(FeedbackApi.Submission input) {
        return runId.equals(input.runId()) && jobId.equals(input.jobId()) && category == input.category()
                && scope == input.scope() && Objects.equals(note, input.note())
                && Objects.equals(requestedVersion, input.expectedPreferenceVersion());
    }

    boolean withdraw() {
        if (withdrawnAt != null) return false;
        withdrawnAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        return true;
    }

    View view() {
        return new View(id, runId, jobId, jobContentHash, category, scope, note,
                preferenceVersion, createdAt, withdrawnAt, preferenceState);
    }

    public record View(UUID id, UUID runId, UUID jobId, String jobContentHash, Category category,
                       Scope scope, String note, long preferenceVersion, Instant createdAt,
                       Instant withdrawnAt, Preferences.State preferenceState) { }
}
