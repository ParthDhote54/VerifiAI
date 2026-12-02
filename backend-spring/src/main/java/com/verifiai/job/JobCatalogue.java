package com.verifiai.job;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.verifiai.audit.AuditLog;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.stream.Collectors;

import static com.verifiai.job.JobData.ImportStatus.*;

@Service
public class JobCatalogue {
    private final Jobs jobs;
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final AuditLog audit;

    public JobCatalogue(Jobs jobs, JdbcTemplate jdbc, ObjectMapper mapper, AuditLog audit) {
        this.jobs = jobs;
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.audit = audit;
    }

    public record ImportResult(Map<JobData.ImportStatus, Long> counts, List<JobData.ImportItem> items) { }
    private record Alias(UUID jobId, String hash, String url) { }

    @Transactional
    public ImportResult importJobs(String actor, JobData.ImportBatch batch) {
        var normalized = batch.jobs().stream().map(JobData::normalize).toList();
        jdbc.execute("SELECT pg_advisory_xact_lock(7415101)");
        List<JobData.ImportItem> results = normalized.stream().map(this::importOne).toList();
        audit.record(null, actor, "JOBS_IMPORTED", null);
        return new ImportResult(results.stream().collect(Collectors.groupingBy(JobData.ImportItem::status, Collectors.counting())), results);
    }

    private JobData.ImportItem importOne(JobData.Details entry) {
        var source = entry.source();
        var fact = entry.facts();
        String fingerprint = hash(new Object[]{fact, source.synthetic()});
        // Without a description, separate sources may describe separate openings with identical metadata.
        if (fact.description() == null) fingerprint = hash(new Object[]{fingerprint, source.name(), source.externalId()});
        String identity = hash(new Object[]{fact.company(), fact.title(), fact.location(), source.synthetic()});
        String payload = hash(entry);
        var alias = jdbc.query("SELECT job_id, payload_hash, details #>> '{source,url}' FROM business.job_source WHERE source = ? AND source_id = ?",
                (rs, row) -> new Alias(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3)), source.name(), source.externalId())
                .stream().findFirst().orElse(null);
        if (alias != null && alias.hash.equals(payload)) {
            if (alias.url == null && source.url() != null) saveAlias(entry, alias.jobId, payload);
            return item(source, alias.jobId, REPLAY);
        }

        var exact = jobs.findByFingerprint(fingerprint).orElse(null);
        if (exact != null && (alias == null || !exact.id().equals(alias.jobId))) {
            saveAlias(entry, exact.id(), payload);
            if (alias != null) repairOldCanonical(alias.jobId, source);
            return item(source, exact.id(), CONFIRMED_DUPLICATE);
        }
        if (alias != null && references(alias.jobId) == 1) {
            var current = jobs.findById(alias.jobId).orElseThrow();
            current.update(entry, fingerprint, identity);
            saveAlias(entry, current.id(), payload);
            return item(source, current.id(), UPDATED);
        }
        if (exact != null) {
            saveAlias(entry, exact.id(), payload);
            if (sameSource(exact.view().details().source(), source)) exact.update(entry, fingerprint, identity);
            return item(source, exact.id(), UPDATED);
        }

        boolean potential = jobs.existsByIdentityKey(identity);
        var created = jobs.saveAndFlush(new JobOpportunity(entry, fingerprint, identity));
        saveAlias(entry, created.id(), payload);
        if (alias != null) repairOldCanonical(alias.jobId, source);
        return item(source, created.id(), potential ? POTENTIAL_DUPLICATE : INSERTED);
    }

    private void saveAlias(JobData.Details entry, UUID id, String hash) {
        var source = entry.source();
        jdbc.update("""
                INSERT INTO business.job_source (source, source_id, job_id, payload_hash, created_at, updated_at, details)
                VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, CAST(? AS jsonb))
                ON CONFLICT (source, source_id) DO UPDATE
                SET job_id = EXCLUDED.job_id, payload_hash = EXCLUDED.payload_hash, details = EXCLUDED.details, updated_at = CURRENT_TIMESTAMP
                """, source.name(), source.externalId(), id, hash, json(entry));
    }

    private long references(UUID id) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM business.job_source WHERE job_id = ?", Long.class, id);
    }

    private void repairOldCanonical(UUID id, JobData.Source moved) {
        var job = jobs.findById(id).orElseThrow();
        if (!sameSource(job.view().details().source(), moved)) return;
        var replacement = jdbc.query("""
                SELECT details FROM business.job_source WHERE job_id = ? ORDER BY created_at, source, source_id LIMIT 1
                """, (rs, row) -> details(rs.getString(1)), id).stream().findFirst();
        if (replacement.isPresent()) job.replaceSource(replacement.get());
        else jobs.delete(job);
    }

    private boolean sameSource(JobData.Source first, JobData.Source other) {
        return first.name().equals(other.name()) && first.externalId().equals(other.externalId());
    }

    private JobData.Details details(String encoded) {
        try {
            return mapper.readValue(encoded, JobData.Details.class);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Cannot read catalogue provenance", error);
        }
    }

    private String json(JobData.Details value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Cannot write catalogue provenance", error);
        }
    }

    private JobData.ImportItem item(JobData.Source source, UUID id, JobData.ImportStatus status) {
        return new JobData.ImportItem(source.name(), source.externalId(), id, status);
    }

    private String hash(Object value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(mapper.writeValueAsBytes(value)));
        } catch (NoSuchAlgorithmException | JsonProcessingException error) {
            throw new IllegalStateException("Cannot fingerprint a normalized job", error);
        }
    }
}
