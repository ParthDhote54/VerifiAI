package com.verifiai.recommendation;

import com.verifiai.integration.AiContracts;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RecommendationRuns extends JpaRepository<RecommendationRun, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from RecommendationRun r where r.id = :id and r.candidateId = :candidateId")
    Optional<RecommendationRun> findOwnedForWrite(UUID id, UUID candidateId);

    @Query(value = """
            SELECT * FROM business.recommendation_run WHERE status='RUNNING' AND created_at <= :cutoff
            ORDER BY created_at, id LIMIT 100 FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<RecommendationRun> expiredForUpdate(Instant cutoff);

    interface HistoryEntry {
        UUID getId();
        long getPreferenceVersion();
        RecommendationRun.Status getStatus();
        AiContracts.Mode getMode();
        String getErrorCode();
        Instant getCreatedAt();
        Instant getFinishedAt();
    }

    @Query(value = """
            select r.id as id, r.preferenceVersion as preferenceVersion, r.status as status,
                   r.mode as mode, r.errorCode as errorCode, r.createdAt as createdAt, r.finishedAt as finishedAt
            from RecommendationRun r where r.candidateId = :candidateId order by r.createdAt desc, r.id desc
            """, countQuery = "select count(r) from RecommendationRun r where r.candidateId = :candidateId")
    Page<HistoryEntry> history(UUID candidateId, Pageable page);
}
