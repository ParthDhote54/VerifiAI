package com.verifiai.candidate;

import com.verifiai.common.ApiException;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import java.util.Optional;
import java.util.UUID;

public interface Candidates extends JpaRepository<Candidate, UUID> {
    Optional<Candidate> findByOwner(String owner);
    Optional<Candidate> findByIdAndOwner(UUID id, String owner);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Candidate c where c.owner = :owner")
    Optional<Candidate> findForPreferenceWrite(String owner);

    default Candidate owned(String owner) { return findByOwner(owner).orElseThrow(ApiException::missing); }
}
