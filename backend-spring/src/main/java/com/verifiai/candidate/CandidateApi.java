package com.verifiai.candidate;

import com.verifiai.audit.AuditLog;
import com.verifiai.common.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/candidates")
public class CandidateApi {
    public record Input(@NotBlank @Size(max = 100) String name,
                        @DecimalMin("0") @DecimalMax("60") @Digits(integer = 2, fraction = 2) BigDecimal experienceYears,
                        @NotNull @Size(max = 40) List<@NotBlank @Size(max = 50) String> skills,
                        @Pattern(regexp = "[a-zA-Z]{2}") String region,
                        @Size(max = 16) List<@NotNull @Pattern(regexp = "[a-zA-Z]{2}") String> workAuthorizations,
                        @Size(max = 140) String headline, @Size(max = 100) String education, @Size(max = 1000) String background) { }
    public record Update(@NotNull @PositiveOrZero Long version, @NotNull @Valid Input profile) { }
    public record Profile(UUID id, String name, BigDecimal experienceYears, List<String> skills,
                          long version, Instant createdAt, Instant updatedAt, String region, List<String> workAuthorizations,
                          String headline, String education, String background) { }

    private final Candidates candidates;
    private final AuditLog audit;

    public CandidateApi(Candidates candidates, AuditLog audit) {
        this.candidates = candidates;
        this.audit = audit;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public Profile create(Principal actor, @Valid @RequestBody Input input) {
        Candidate candidate = new Candidate(actor.getName(), input.name(), input.experienceYears(), input.skills(),
                input.region(), input.workAuthorizations());
        candidate.describe(input.headline(), input.education(), input.background());
        try {
            candidates.saveAndFlush(candidate);
        } catch (DataIntegrityViolationException duplicate) {
            throw ApiException.conflict("This account already owns a candidate profile");
        }
        audit.record(candidate.id(), actor.getName(), "CANDIDATE_CREATED", candidate.id());
        return candidate.profile();
    }

    @GetMapping("/{id}")
    public Profile read(Principal actor, @PathVariable UUID id) {
        return candidates.findByIdAndOwner(id, actor.getName()).orElseThrow(ApiException::missing).profile();
    }

    @GetMapping("/me")
    public Profile current(Principal actor) { return candidates.owned(actor.getName()).profile(); }

    @PutMapping("/{id}")
    @Transactional
    public Profile update(Principal actor, @PathVariable UUID id, @Valid @RequestBody Update input) {
        Candidate candidate = candidates.findByIdAndOwner(id, actor.getName()).orElseThrow(ApiException::missing);
        if (!candidate.rowVersion().equals(input.version())) throw ApiException.conflict("Candidate version has changed");
        candidate.reviseProfile(input.profile().name(), input.profile().experienceYears(), input.profile().skills(),
                input.profile().region(), input.profile().workAuthorizations());
        candidate.describe(input.profile().headline(), input.profile().education(), input.profile().background());
        candidates.flush();
        audit.record(candidate.id(), actor.getName(), "CANDIDATE_UPDATED", candidate.id());
        return candidate.profile();
    }
}
