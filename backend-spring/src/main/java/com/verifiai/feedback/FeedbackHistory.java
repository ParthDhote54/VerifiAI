package com.verifiai.feedback;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface FeedbackHistory extends JpaRepository<Feedback, UUID> {
    Optional<Feedback> findByCandidateIdAndIdempotencyKey(UUID candidateId, UUID idempotencyKey);
    Optional<Feedback> findByIdAndCandidateId(UUID id, UUID candidateId);
    Page<Feedback> findByCandidateIdOrderByCreatedAtDescIdDesc(UUID candidateId, Pageable page);

    @Query(value = """
            SELECT DISTINCT job_id FROM business.candidate_feedback
            WHERE candidate_id = :candidateId AND scope = 'JOB'
              AND category = 'NOT_INTERESTED' AND withdrawn_at IS NULL
            """, nativeQuery = true)
    Set<UUID> suppressedIds(UUID candidateId);
}
