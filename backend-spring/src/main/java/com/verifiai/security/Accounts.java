package com.verifiai.security;

import com.verifiai.audit.AuditLog;
import com.verifiai.candidate.Candidate;
import com.verifiai.candidate.Candidates;
import com.verifiai.common.ApiException;
import com.verifiai.config.Settings;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class Accounts {
    public enum Onboarding { PROFILE, PREFERENCES, COMPLETE }
    public record Account(UUID id, String username, String role, Onboarding onboarding, String passwordHash, boolean active) {}

    private final JdbcTemplate jdbc;
    private final Candidates candidates;
    private final AuditLog audit;
    private final PasswordEncoder encoder;
    private final Map<String, String> operatorHashes;

    public Accounts(JdbcTemplate jdbc, Candidates candidates, AuditLog audit, PasswordEncoder encoder, Settings settings) {
        this.jdbc = jdbc;
        this.candidates = candidates;
        this.audit = audit;
        this.encoder = encoder;
        operatorHashes = Map.of("candidate", encoder.encode(settings.candidatePassword()),
                "candidate2", encoder.encode(settings.secondCandidatePassword()), "catalogue-admin", encoder.encode(settings.adminPassword()));
    }

    static String username(String value) { return value.strip().toLowerCase(Locale.ROOT); }

    public Account find(String username) {
        return jdbc.query("SELECT id, username, role, onboarding, password_hash, status FROM business.app_user WHERE username = ?",
                (row, index) -> new Account(row.getObject("id", UUID.class), row.getString("username"), row.getString("role"),
                        Onboarding.valueOf(row.getString("onboarding")), row.getString("password_hash"), "ACTIVE".equals(row.getString("status"))),
                username).stream().findFirst().orElseThrow(() -> new UsernameNotFoundException("Account unavailable"));
    }

    public UserDetails details(String input, boolean operatorOnly) {
        String name = username(input);
        if (operatorOnly && !operatorHashes.containsKey(name)) throw new UsernameNotFoundException("Account unavailable");
        Account account = find(name);
        String hash = account.passwordHash() == null ? operatorHashes.get(name) : account.passwordHash();
        return User.withUsername(name).password(hash).roles(account.role()).disabled(!account.active()).build();
    }

    @Transactional
    public void register(String name, String rawUsername, String password) {
        String username = username(rawUsername);
        if (!username.matches("[a-z0-9][a-z0-9._-]{2,79}") || !validPassword(password)) {
            throw ApiException.invalid("Use a username with 3–80 letters, digits, dots, underscores or hyphens, and a password with 12 characters and at most 72 UTF-8 bytes");
        }
        UUID user = UUID.randomUUID();
        int inserted = jdbc.update("INSERT INTO business.app_user (id, username, password_hash, role) VALUES (?, ?, ?, 'CANDIDATE') ON CONFLICT (username) DO NOTHING",
                user, username, encoder.encode(password));
        if (inserted != 1) throw ApiException.conflict("That username is unavailable");
        var candidate = candidates.saveAndFlush(new Candidate(username, name, null, List.of()));
        audit.record(candidate.id(), username, "CANDIDATE_CREATED", candidate.id());
    }

    public static boolean validPassword(String password) {
        return password.codePointCount(0, password.length()) >= 12 && password.getBytes(StandardCharsets.UTF_8).length <= 72;
    }

    @Transactional
    public void advance(String owner, Onboarding next, Long preferenceVersion) {
        var candidate = candidates.findForPreferenceWrite(owner).orElseThrow(ApiException::missing);
        var current = find(owner).onboarding();
        if (current == next) return;
        if (next == Onboarding.PROFILE || next.ordinal() != current.ordinal() + 1) throw ApiException.conflict("Complete the previous onboarding step first");
        if (next == Onboarding.PREFERENCES && (candidate.experienceYears() == null || candidate.skills().isEmpty())) {
            throw ApiException.invalid("Save your experience and at least one skill before continuing");
        }
        if (next == Onboarding.COMPLETE && (preferenceVersion == null || preferenceVersion != candidate.preferenceVersion())) {
            throw ApiException.conflict("Review the current preference version before confirming");
        }
        jdbc.update("UPDATE business.app_user SET onboarding=?, updated_at=now() WHERE username=?", next.name(), owner);
    }
}
