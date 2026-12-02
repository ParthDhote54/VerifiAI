package com.verifiai.feedback;

import com.verifiai.audit.AuditLog;
import com.verifiai.candidate.Candidates;
import com.verifiai.common.ApiException;
import com.verifiai.preference.PreferenceWriter;
import com.verifiai.preference.Preferences;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
class FeedbackWriter {
    private final Candidates candidates;
    private final FeedbackHistory history;
    private final PreferenceWriter preferences;
    private final AuditLog audit;

    FeedbackWriter(Candidates candidates, FeedbackHistory history, PreferenceWriter preferences, AuditLog audit) {
        this.candidates = candidates;
        this.history = history;
        this.preferences = preferences;
        this.audit = audit;
    }

    @Transactional
    public Feedback.View submit(String owner, UUID expectedCandidate, FeedbackApi.Submission input,
                                String jobContentHash, Preferences.Extraction proposal) {
        var candidate = candidates.findForPreferenceWrite(owner).orElseThrow(ApiException::missing);
        if (!candidate.id().equals(expectedCandidate)) throw ApiException.missing();
        var existing = history.findByCandidateIdAndIdempotencyKey(candidate.id(), input.idempotencyKey());
        if (existing.isPresent()) return replay(existing.get(), input);
        var version = candidate.preferenceVersion();
        var state = proposal == null ? null : preferences.apply(owner, input.expectedPreferenceVersion(), proposal, true);
        var feedback = history.save(new Feedback(candidate.id(), input, jobContentHash, version, state)).view();
        audit.record(candidate.id(), owner, "FEEDBACK_RECORDED", feedback.id());
        return feedback;
    }

    @Transactional
    public Feedback.View withdraw(String owner, UUID id) {
        var candidate = candidates.findForPreferenceWrite(owner).orElseThrow(ApiException::missing);
        var feedback = history.findByIdAndCandidateId(id, candidate.id()).orElseThrow(ApiException::missing);
        if (feedback.view().scope() == Feedback.Scope.PREFERENCE) {
            throw ApiException.conflict("Use preference settings to correct a persistent preference");
        }
        if (feedback.withdraw()) audit.record(candidate.id(), owner, "FEEDBACK_WITHDRAWN", id);
        return feedback.view();
    }

    static Feedback.View replay(Feedback feedback, FeedbackApi.Submission input) {
        if (!feedback.matches(input)) throw ApiException.conflict("Idempotency key was already used for different feedback");
        return feedback.view();
    }
}
