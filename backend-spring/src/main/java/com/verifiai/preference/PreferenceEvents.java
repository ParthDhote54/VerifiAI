package com.verifiai.preference;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;

public interface PreferenceEvents extends JpaRepository<PreferenceEvent, UUID> {
    Page<PreferenceEvent> findByCandidateIdOrderByVersionDesc(UUID candidateId, Pageable page);

    Optional<PreferenceEvent> findByCandidateIdAndVersion(UUID candidateId, long version);
}
