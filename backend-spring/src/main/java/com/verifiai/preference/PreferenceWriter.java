package com.verifiai.preference;

import com.verifiai.audit.AuditLog;
import com.verifiai.candidate.Candidates;
import com.verifiai.candidate.Candidate;
import com.verifiai.common.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

@Service
public class PreferenceWriter {
    private final Candidates candidates;
    private final PreferenceEvents events;
    private final AuditLog audit;

    public PreferenceWriter(Candidates candidates, PreferenceEvents events, AuditLog audit) {
        this.candidates = candidates;
        this.events = events;
        this.audit = audit;
    }

    @Transactional
    public Preferences.State apply(String owner, long version, Preferences.Extraction proposal, boolean extracted) {
        var candidate = candidates.findForPreferenceWrite(owner).orElseThrow(ApiException::missing);
        var staged = preview(candidate, version, proposal, extracted);
        if (!staged.clarifications().isEmpty() || staged.rules().equals(candidate.rules())) return staged;
        candidate.revisePreferences(staged.rules());
        events.save(new PreferenceEvent(candidate.id(), candidate.preferenceVersion(), proposal.operations(),
                extracted ? proposal.providerModel() : null));
        audit.record(candidate.id(), owner, "PREFERENCES_UPDATED", candidate.id());
        return new Preferences.State(candidate.preferenceVersion(), staged.rules(), List.of());
    }

    static Preferences.State preview(Candidate candidate, long version, Preferences.Extraction proposal, boolean extracted) {
        checkVersion(version, candidate.preferenceVersion());
        var clarifications = new java.util.ArrayList<>(proposal.clarifications());
        if (proposal.operations().stream().anyMatch(operation -> operation.kind() == Preferences.Kind.CLARIFY) && clarifications.isEmpty()) {
            clarifications.add("Which preference should be updated, and what should it be set to?");
        }
        if (proposal.operations().isEmpty() && clarifications.isEmpty()) clarifications.add("Please specify a career preference to change.");
        if (!clarifications.isEmpty()) return new Preferences.State(version, candidate.rules(), List.copyOf(clarifications));

        List<Preferences.Rule> rules;
        try {
            rules = Preferences.apply(candidate.rules(), proposal.operations());
        } catch (ApiException invalid) {
            if (!extracted) throw invalid;
            return new Preferences.State(version, candidate.rules(), List.of(invalid.getMessage()));
        }
        return new Preferences.State(version, rules, List.of());
    }

    static void checkVersion(long expected, long actual) {
        if (expected != actual) throw ApiException.conflict("Preference version has changed");
    }
}
