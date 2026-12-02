package com.verifiai.candidate;

import com.verifiai.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;

@RestController
@RequestMapping("/api/v1/candidates/me")
public class PrivacyApi {
    private final JdbcTemplate database;
    private final Candidates candidates;

    public PrivacyApi(JdbcTemplate database, Candidates candidates) {
        this.database = database;
        this.candidates = candidates;
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void delete(Principal actor) {
        var candidate = candidates.findForPreferenceWrite(actor.getName()).orElseThrow(ApiException::missing);
        var id = candidate.id();
        database.update("DELETE FROM business.candidate_feedback WHERE candidate_id = ?", id);
        database.update("DELETE FROM business.recommendation_run WHERE candidate_id = ?", id);
        database.update("DELETE FROM business.preference_event WHERE candidate_id = ?", id);
        database.update("DELETE FROM business.audit_event WHERE candidate_id = ?", id);
        candidates.delete(candidate);
        database.update("UPDATE business.app_user SET onboarding='PROFILE', updated_at=now() WHERE username=? AND password_hash IS NOT NULL", actor.getName());
    }
}
