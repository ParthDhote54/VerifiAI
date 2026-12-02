package com.verifiai.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.net.URI;
import java.time.Duration;
import java.util.Set;

@Validated
@ConfigurationProperties("verifiai")
public record Settings(@NotNull URI aiUrl, @NotBlank @Size(min = 24) String aiToken,
                       @NotBlank @Size(min = 12, max = 64) String candidatePassword,
                       @NotBlank @Size(min = 12, max = 64) String secondCandidatePassword,
                       @NotBlank @Size(min = 12, max = 64) String adminPassword,
                       @NotNull Duration readTimeout, @NotNull Duration connectTimeout,
                       @NotNull Duration runDeadline) {
    public Settings {
        if (aiUrl == null || aiUrl.getHost() == null || aiUrl.getUserInfo() != null
                || !Set.of("http", "https").contains(aiUrl.getScheme())) {
            throw new IllegalArgumentException("AI URL must be an HTTP(S) service URL");
        }
        if (readTimeout == null || !readTimeout.isPositive() || connectTimeout == null
                || !connectTimeout.isPositive() || runDeadline == null || !runDeadline.isPositive()) {
            throw new IllegalArgumentException("AI timeouts and run deadline must be positive");
        }
    }

    @Override public String toString() { return "VerifiAI settings"; }
}
