package com.verifiai.feedback;

import com.verifiai.candidate.Candidates;
import com.verifiai.common.ApiException;
import com.verifiai.common.PageResult;
import com.verifiai.integration.AiClient;
import com.verifiai.preference.Preferences;
import com.verifiai.recommendation.RunStore;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/feedback")
public class FeedbackApi {
    public record Submission(@NotNull UUID runId, @NotNull UUID jobId, @NotNull UUID idempotencyKey,
                             @NotNull Feedback.Category category, @NotNull Feedback.Scope scope,
                             @Size(max = 500) String note, @PositiveOrZero Long expectedPreferenceVersion) {
        public Submission {
            if (note != null) note = note.isBlank() ? null : note.strip();
        }
    }

    private final Candidates candidates;
    private final FeedbackHistory history;
    private final FeedbackWriter writer;
    private final RunStore runs;
    private final AiClient ai;

    FeedbackApi(Candidates candidates, FeedbackHistory history, FeedbackWriter writer, RunStore runs, AiClient ai) {
        this.candidates = candidates;
        this.history = history;
        this.writer = writer;
        this.runs = runs;
        this.ai = ai;
    }

    @PostMapping
    public Feedback.View submit(Principal actor, @Valid @RequestBody Submission input) {
        var owner = actor.getName();
        var candidate = candidates.owned(owner);
        var existing = history.findByCandidateIdAndIdempotencyKey(candidate.id(), input.idempotencyKey());
        if (existing.isPresent()) return FeedbackWriter.replay(existing.get(), input);

        var result = runs.read(owner, input.runId()).result();
        if (result == null) throw ApiException.missing();
        var job = java.util.stream.Stream.of(result.accepted(), result.needsVerification(), result.rejected())
                .flatMap(List::stream).map(item -> item.job()).filter(item -> item.id().equals(input.jobId())).findFirst()
                .orElseThrow(ApiException::missing);

        Preferences.Extraction proposal = null;
        if (input.scope() == Feedback.Scope.PREFERENCE) {
            if (input.note() == null || input.expectedPreferenceVersion() == null) {
                throw ApiException.invalid("A persistent preference change needs an explicit note and expected preference version");
            }
            if (input.expectedPreferenceVersion() != candidate.preferenceVersion()) {
                throw ApiException.conflict("Preference version has changed");
            }
            proposal = ai.extract(new Preferences.ExtractionRequest(input.note(), candidate.preferenceVersion(), candidate.rules(), List.of()));
        }
        return writer.submit(owner, candidate.id(), input, job.contentHash(), proposal);
    }

    @GetMapping
    public PageResult<Feedback.View> list(Principal actor, @RequestParam(defaultValue = "0") @Min(0) @Max(10000) int page,
                                          @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        var candidate = candidates.owned(actor.getName());
        return PageResult.from(history.findByCandidateIdOrderByCreatedAtDescIdDesc(candidate.id(), PageRequest.of(page, size)).map(Feedback::view));
    }

    @DeleteMapping("/{id}")
    public Feedback.View withdraw(Principal actor, @PathVariable UUID id) {
        return writer.withdraw(actor.getName(), id);
    }
}
