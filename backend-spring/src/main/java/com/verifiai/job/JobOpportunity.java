package com.verifiai.job;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;
import java.util.UUID;

@Entity
public class JobOpportunity {
    @Id private UUID id;
    private String fingerprint;
    private String identityKey;
    @Enumerated(EnumType.STRING) private JobFacts.Role role;
    @Enumerated(EnumType.STRING) private JobFacts.Employment employmentType;
    @JdbcTypeCode(SqlTypes.JSON) private JobData.Details details;
    private Instant createdAt;
    private Instant updatedAt;

    protected JobOpportunity() { }

    JobOpportunity(JobData.Details details, String fingerprint, String identityKey) {
        id = UUID.randomUUID();
        createdAt = Instant.now();
        update(details, fingerprint, identityKey);
    }

    void update(JobData.Details details, String fingerprint, String identityKey) {
        this.details = details;
        this.fingerprint = fingerprint;
        this.identityKey = identityKey;
        role = details.facts().role();
        employmentType = details.facts().employmentType();
        updatedAt = Instant.now();
    }

    void replaceSource(JobData.Details replacement) { update(replacement, fingerprint, identityKey); }

    UUID id() { return id; }
    public JobData.View view() { return new JobData.View(id, fingerprint, details, createdAt, updatedAt); }
}
