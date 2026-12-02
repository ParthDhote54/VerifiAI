package com.verifiai.job;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.verifiai.common.ApiException;
import com.verifiai.common.Text;
import com.verifiai.job.JobFacts.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.UUID;

public final class JobData {
    private JobData() { }

    public record Input(@NotBlank @Size(max = 60) String source, @NotBlank @Size(max = 160) String sourceId,
                        @Size(max = 500) String sourceUrl, @NotNull Boolean synthetic,
                        @NotBlank @Size(max = 160) String title, @NotBlank @Size(max = 160) String company,
                        @Size(max = 5000) String description, Role role, Employment employmentType, CompanyType companyType,
                        @Size(max = 80) String industry, @Size(max = 80) String location, WorkMode workMode, Level experienceLevel,
                        @DecimalMin("0") @DecimalMax("60") @Digits(integer = 2, fraction = 2) BigDecimal minYears,
                        @DecimalMin("0") @DecimalMax("60") @Digits(integer = 2, fraction = 2) BigDecimal maxYears,
                        @Valid Money compensation, @Size(max = 30) List<@NotBlank @Size(max = 50) String> skills,
                        Instant postedAt, Instant expiresAt, @Valid Conditions conditions) {
        public Input(String source, String sourceId, String sourceUrl, Boolean synthetic, String title, String company,
                     String description, Role role, Employment employmentType, CompanyType companyType, String industry,
                     String location, WorkMode workMode, Level experienceLevel, BigDecimal minYears, BigDecimal maxYears,
                     Money compensation, List<String> skills, Instant postedAt, Instant expiresAt) {
            this(source, sourceId, sourceUrl, synthetic, title, company, description, role, employmentType, companyType,
                    industry, location, workMode, experienceLevel, minYears, maxYears, compensation, skills, postedAt, expiresAt, null);
        }
    }

    public enum DisputedField {
        ROLE("role"), EMPLOYMENT_TYPE("employmentType"), COMPANY_TYPE("companyType"), EXPERIENCE_LEVEL("experienceLevel"),
        EXPERIENCE_YEARS("minYears"), COMPENSATION("compensation"), LOCATION("location"), WORK_MODE("workMode"),
        SKILLS("skills"), REMOTE_REGIONS("remoteRegions"), WORK_AUTHORIZATION("workAuthorizationRegions"),
        EXPIRATION("expiresAt");

        private final String field;
        DisputedField(String field) { this.field = field; }
        public String field() { return field; }
    }

    public record Conditions(@Valid Money maxCompensation,
                             @Size(max = 32) List<@NotNull @Pattern(regexp = "[a-zA-Z]{2}") String> remoteRegions,
                             @Size(max = 32) List<@NotNull @Pattern(regexp = "[a-zA-Z]{2}") String> workAuthorizationRegions,
                             @Size(max = 30) List<@NotBlank @Size(max = 50) String> requiredSkills,
                             Boolean experiencePreferred,
                             Instant verifiedUntil,
                             @Size(max = 20) List<@NotNull DisputedField> disputedFields) { }

    public record Source(String name, String externalId, String url, boolean synthetic) { }
    public record Facts(String title, String company, String description, Role role, Employment employmentType,
                        CompanyType companyType, String industry, String location, WorkMode workMode, Level experienceLevel,
                        BigDecimal minYears, BigDecimal maxYears, Money compensation, List<String> skills,
                        Instant postedAt, Instant expiresAt,
                        @JsonInclude(JsonInclude.Include.NON_NULL) Conditions conditions) {
        public Facts(String title, String company, String description, Role role, Employment employmentType,
                     CompanyType companyType, String industry, String location, WorkMode workMode, Level experienceLevel,
                     BigDecimal minYears, BigDecimal maxYears, Money compensation, List<String> skills,
                     Instant postedAt, Instant expiresAt) {
            this(title, company, description, role, employmentType, companyType, industry, location, workMode,
                    experienceLevel, minYears, maxYears, compensation, skills, postedAt, expiresAt, null);
        }
    }
    public record Details(Facts facts, Source source, String originalTitle, String originalDescription) { }
    public record View(UUID id, String contentHash, Details details, Instant createdAt, Instant updatedAt) { }
    public record ImportBatch(@NotEmpty @Size(max = 100) List<@NotNull @Valid Input> jobs) { }
    public enum ImportStatus { INSERTED, UPDATED, REPLAY, CONFIRMED_DUPLICATE, POTENTIAL_DUPLICATE }
    public record ImportItem(String source, String sourceId, UUID id, ImportStatus status) { }

    public static Details normalize(Input input) {
        if (input.postedAt != null && input.expiresAt != null && input.expiresAt.isBefore(input.postedAt)) {
            throw ApiException.invalid("Expiry precedes the job posting time");
        }
        if (input.sourceUrl != null) {
            try {
                URI url = URI.create(input.sourceUrl);
                if (!("https".equals(url.getScheme()) || "http".equals(url.getScheme())) || url.getHost() == null || url.getUserInfo() != null) {
                    throw new IllegalArgumentException();
                }
            } catch (IllegalArgumentException invalid) {
                throw ApiException.invalid("Job source URL must be an HTTP(S) URL");
            }
        }
        String title = Text.key(input.title);
        String location = optional(input.location);
        Role role = input.role != null ? input.role : inferRole(title);
        Employment employment = input.employmentType;
        if (employment == null && title.matches(".*\\b(intern|internship)\\b.*")) employment = Employment.INTERNSHIP;
        Money money = input.compensation == null ? null : new Money(decimal(input.compensation.amount()),
                input.compensation.currency(), input.compensation.period(), input.compensation.kind());
        var facts = new Facts(title, Text.key(input.company), optional(input.description), role, employment,
                input.companyType, optional(input.industry), location == null ? null : Text.location(location), input.workMode,
                input.experienceLevel, decimal(input.minYears), decimal(input.maxYears), money,
                input.skills == null ? null : Text.skills(input.skills), input.postedAt, input.expiresAt, conditions(input));
        String source = Text.key(input.source);
        if (source.isBlank() || source.length() > 60) throw ApiException.invalid("Normalized job source must contain 1 to 60 characters");
        return new Details(facts, new Source(source, input.sourceId.strip(), input.sourceUrl, input.synthetic),
                input.title, input.description);
    }

    private static String optional(String value) { return value == null || value.isBlank() ? null : Text.key(value); }

    private static BigDecimal decimal(BigDecimal value) { return value == null ? null : value.stripTrailingZeros(); }

    private static Conditions conditions(Input input) {
        var conditions = input.conditions;
        var disputes = new ArrayList<DisputedField>();
        if (conditions != null && conditions.disputedFields != null) disputes.addAll(conditions.disputedFields);
        if (input.employmentType == Employment.FULL_TIME && Text.key(input.title).matches(".*\\b(intern|internship)\\b.*")) {
            disputes.add(DisputedField.EMPLOYMENT_TYPE);
        }
        if (input.minYears != null && input.maxYears != null && input.minYears.compareTo(input.maxYears) > 0) {
            disputes.add(DisputedField.EXPERIENCE_YEARS);
        }
        if (conditions == null) return disputes.isEmpty() ? null : new Conditions(null, null, null, null, null, null, List.copyOf(disputes));
        var ceiling = conditions.maxCompensation;
        if (ceiling != null) {
            ceiling = new Money(decimal(ceiling.amount()), ceiling.currency(), ceiling.period(), ceiling.kind());
            if (input.compensation != null && (!input.compensation.comparableTo(ceiling)
                    || input.compensation.period() != ceiling.period() || input.compensation.amount().compareTo(ceiling.amount()) > 0)) {
                disputes.add(DisputedField.COMPENSATION);
            }
        }
        if (ceiling == null && conditions.remoteRegions == null && conditions.workAuthorizationRegions == null
                && conditions.requiredSkills == null && conditions.experiencePreferred == null && conditions.verifiedUntil == null
                && disputes.isEmpty()) return null;
        return new Conditions(ceiling, Text.regions(conditions.remoteRegions), Text.regions(conditions.workAuthorizationRegions),
                conditions.requiredSkills == null ? null : Text.skills(conditions.requiredSkills), conditions.experiencePreferred,
                conditions.verifiedUntil, disputes.stream().distinct().sorted(Comparator.naturalOrder()).toList());
    }

    private static Role inferRole(String title) {
        if (title.matches(".*\\b(forward deployed|forward-deployed|fde)\\b.*")) return Role.FORWARD_DEPLOYED;
        if (title.matches(".*\\b(back[ -]?end|server-side)\\b.*")) return Role.BACKEND;
        if (title.matches(".*\\b(front[ -]?end)\\b.*")) return Role.FRONTEND;
        return null;
    }
}
