package com.verifiai.job;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import java.util.Optional;
import java.util.UUID;

public interface Jobs extends JpaRepository<JobOpportunity, UUID> {
    Optional<JobOpportunity> findByFingerprint(String fingerprint);
    boolean existsByIdentityKey(String identityKey);

    @Query("select j from JobOpportunity j where (:role is null or j.role = :role) and (:employment is null or j.employmentType = :employment)")
    Page<JobOpportunity> search(JobFacts.Role role, JobFacts.Employment employment, Pageable page);
}
