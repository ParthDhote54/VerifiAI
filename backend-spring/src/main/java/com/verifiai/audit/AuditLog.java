package com.verifiai.audit;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class AuditLog {
    private final JdbcTemplate jdbc;

    public AuditLog(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public void record(UUID candidateId, String actor, String action, UUID objectId) {
        jdbc.update("INSERT INTO business.audit_event VALUES (?, ?, ?, ?, ?, CURRENT_TIMESTAMP)",
                UUID.randomUUID(), candidateId, actor, action, objectId);
    }
}
