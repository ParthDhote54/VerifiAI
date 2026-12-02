package com.verifiai.security;

import com.verifiai.candidate.Candidates;
import com.verifiai.common.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthApi {
    static final String EXPIRES = "verifiai.sessionExpiry";
    public record Registration(@NotBlank @Size(max = 100) String name, @NotBlank @Size(max = 80) String username,
                               @NotBlank @Size(max = 72) String password) {}
    public record Login(@NotBlank @Size(max = 80) String username, @NotBlank @Size(max = 72) String password) {}
    public record Identity(UUID id, String username, String displayName, UUID candidateId, String role,
                           Accounts.Onboarding onboarding, Instant expiresAt) {}
    public record Progress(@NotNull Accounts.Onboarding step, @PositiveOrZero Long preferenceVersion) {}
    public record Token(String headerName, String token) {}

    private final Accounts accounts;
    private final Candidates candidates;
    private final AuthenticationManager authentication;
    private final HttpSessionSecurityContextRepository contexts;
    private final HttpSessionCsrfTokenRepository csrf;
    private final Duration lifetime;

    public AuthApi(Accounts accounts, Candidates candidates, @Qualifier("sessionAuthentication") AuthenticationManager authentication,
                   HttpSessionSecurityContextRepository contexts, HttpSessionCsrfTokenRepository csrf,
                   @Value("${verifiai.session-lifetime:30m}") Duration lifetime) {
        if (lifetime.isNegative() || lifetime.isZero() || lifetime.compareTo(Duration.ofDays(1)) > 0) throw new IllegalArgumentException("Invalid session lifetime");
        this.accounts = accounts;
        this.candidates = candidates;
        this.authentication = authentication;
        this.contexts = contexts;
        this.csrf = csrf;
        this.lifetime = lifetime;
    }

    @GetMapping("/csrf")
    Token csrf(CsrfToken value) { return new Token(value.getHeaderName(), value.getToken()); }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    Identity register(@Valid @RequestBody Registration input, HttpServletRequest request, HttpServletResponse response) {
        accounts.register(input.name(), input.username(), input.password());
        return signIn(input.username(), input.password(), request, response);
    }

    @PostMapping("/login")
    Identity login(@Valid @RequestBody Login input, HttpServletRequest request, HttpServletResponse response) {
        return signIn(input.username(), input.password(), request, response);
    }

    @GetMapping("/me")
    Identity me(Principal principal, HttpServletRequest request) {
        return identity(principal.getName(), request.getSession(false) == null ? null : (Instant) request.getSession(false).getAttribute(EXPIRES));
    }

    @PutMapping("/onboarding")
    Identity advance(Principal principal, @Valid @RequestBody Progress input, HttpServletRequest request) {
        accounts.advance(principal.getName(), input.step(), input.preferenceVersion());
        return me(principal, request);
    }

    private Identity signIn(String username, String password, HttpServletRequest request, HttpServletResponse response) {
        try {
            var result = authentication.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(Accounts.username(username), password));
            var previous = request.getSession(false);
            if (previous != null) previous.invalidate();
            var session = request.getSession();
            var expiresAt = Instant.now().plus(lifetime);
            session.setAttribute(EXPIRES, expiresAt);
            csrf.saveToken(null, request, response);
            var context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(result);
            SecurityContextHolder.setContext(context);
            contexts.saveContext(context, request, response);
            return identity(result.getName(), expiresAt);
        } catch (InternalAuthenticationServiceException unavailable) {
            throw ApiException.databaseUnavailable();
        } catch (AuthenticationException | IllegalArgumentException invalid) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Invalid username or password");
        }
    }

    private Identity identity(String username, Instant expiresAt) {
        var account = accounts.find(username);
        var profile = candidates.findByOwner(username).map(candidate -> candidate.profile()).orElse(null);
        return new Identity(account.id(), username, profile == null ? username : profile.name(),
                profile == null ? null : profile.id(), account.role(), account.onboarding(), expiresAt);
    }
}
