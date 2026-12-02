package com.verifiai.preference;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Entity
public class PreferenceEvent {
    @Id private UUID id;
    private UUID candidateId;
    private long version;
    @JdbcTypeCode(SqlTypes.JSON) private List<Preferences.Operation> operations;
    private String providerModel;
    private Instant createdAt;

    protected PreferenceEvent() { }

    PreferenceEvent(UUID candidateId, long version, List<Preferences.Operation> operations, String providerModel) {
        id = UUID.randomUUID();
        this.candidateId = candidateId;
        this.version = version;
        this.operations = List.copyOf(operations);
        this.providerModel = providerModel;
        createdAt = Instant.now();
    }

    public String providerModel() { return providerModel; }

    View view() { return new View(version, operations, createdAt, providerModel); }

    public record View(long version, List<Preferences.Operation> operations, Instant createdAt, String providerModel) { }
}
