package com.verifiai.preference;

import com.verifiai.candidate.Candidates;
import com.verifiai.common.PageResult;
import com.verifiai.common.ApiException;
import com.verifiai.integration.AiClient;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/preferences")
public class PreferenceApi {
    private static final String DRAFT = "verifiai.preferenceDraft";
    private record Draft(UUID id, String owner, long version, Instant expires, Preferences.Extraction proposal) {}
    public record Preview(UUID draftId, Preferences.State state) {}
    public record Confirmation(@NotNull UUID draftId) {}
    private final Candidates candidates;
    private final PreferenceEvents events;
    private final PreferenceWriter writer;
    private final AiClient ai;

    public PreferenceApi(Candidates candidates, PreferenceEvents events, PreferenceWriter writer, AiClient ai) {
        this.candidates = candidates;
        this.events = events;
        this.writer = writer;
        this.ai = ai;
    }

    @GetMapping
    public Preferences.State current(Principal actor) {
        var candidate = candidates.owned(actor.getName());
        return new Preferences.State(candidate.preferenceVersion(), candidate.rules(), List.of());
    }

    @GetMapping("/history")
    public PageResult<PreferenceEvent.View> history(Principal actor, @RequestParam(defaultValue = "0") @Min(0) @Max(10000) int page,
                                                    @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        var candidate = candidates.owned(actor.getName());
        return PageResult.from(events.findByCandidateIdOrderByVersionDesc(candidate.id(), PageRequest.of(page, size)).map(PreferenceEvent::view));
    }

    @PostMapping("/operations")
    public Preferences.State structured(Principal actor, @Valid @RequestBody Preferences.StructuredUpdate input) {
        return writer.apply(actor.getName(), input.expectedVersion(), new Preferences.Extraction(input.operations(), List.of()), false);
    }

    @PostMapping("/messages")
    public Preferences.State message(Principal actor, @Valid @RequestBody Preferences.Message input) {
        var candidate = candidates.owned(actor.getName());
        var proposal = extract(input, candidate);
        return writer.apply(actor.getName(), input.expectedVersion(), proposal, true);
    }

    @PostMapping("/preview")
    public Preview preview(Principal actor, @Valid @RequestBody Preferences.Message input, HttpSession session) {
        session.removeAttribute(DRAFT);
        var candidate = candidates.owned(actor.getName());
        var proposal = extract(input, candidate);
        var state = PreferenceWriter.preview(candidate, input.expectedVersion(), proposal, true);
        if (!state.clarifications().isEmpty()) return new Preview(null, state);
        var draft = new Draft(UUID.randomUUID(), actor.getName(), input.expectedVersion(), Instant.now().plusSeconds(900), proposal);
        session.setAttribute(DRAFT, draft);
        return new Preview(draft.id(), state);
    }

    @PostMapping("/confirm")
    public Preferences.State confirm(Principal actor, @Valid @RequestBody Confirmation input, HttpSession session) {
        if (!(session.getAttribute(DRAFT) instanceof Draft draft) || !draft.id().equals(input.draftId()) || !draft.owner().equals(actor.getName())
                || !Instant.now().isBefore(draft.expires())) throw ApiException.conflict("This preference preview expired. Preview the message again");
        var state = writer.apply(actor.getName(), draft.version(), draft.proposal(), true);
        if (session.getAttribute(DRAFT) == draft) session.removeAttribute(DRAFT);
        return state;
    }

    private Preferences.Extraction extract(Preferences.Message input, com.verifiai.candidate.Candidate candidate) {
        PreferenceWriter.checkVersion(input.expectedVersion(), candidate.preferenceVersion());
        return ai.extract(new Preferences.ExtractionRequest(input.message(), candidate.preferenceVersion(), candidate.rules(), List.of()));
    }
}
