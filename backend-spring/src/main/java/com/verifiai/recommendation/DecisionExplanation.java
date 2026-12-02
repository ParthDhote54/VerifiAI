package com.verifiai.recommendation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.verifiai.job.JobData;
import com.verifiai.job.JobFacts.Money;
import com.verifiai.preference.Preferences.Field;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Component
public class DecisionExplanation {
    public static final String VERSION = "deterministic-evidence-v1";

    public enum Verification { VERIFIED, FIELD_MISSING, FIELD_DISPUTED }
    public enum ClaimType {
        REQUIREMENT_MET, REQUIREMENT_FAILED, NEEDS_VERIFICATION, CONDITIONAL_EXCEPTION,
        PREFERENCE_MATCH, PREFERENCE_MISMATCH, SKILL_OVERLAP, LISTING_FACT, FEEDBACK_APPLIED
    }

    public record EvidenceReference(String field, JsonNode value, UUID jobId, String source, String sourceId,
                                    String sourceVersion, Verification verificationStatus) { }
    public record Claim(String id, ClaimType type, String text, String jobField, Field preferenceField,
                        List<EvidenceReference> evidence) { }
    public record Explanation(String version, String summary, List<Claim> claims) { }

    private final ObjectMapper mapper;

    public DecisionExplanation(ObjectMapper mapper) { this.mapper = mapper; }

    public Explanation generate(JobData.View job, Eligibility.CandidateFacts candidate, Eligibility.Decision decision) {
        var claims = new ArrayList<Claim>();
        for (var reason : decision.reasons()) {
            if (reason.state() == null || reason.state() == Eligibility.State.NOT_APPLICABLE) continue;
            if (reason.code().equals("FEEDBACK_JOB_SUPPRESSED")) {
                claims.add(claim(claims, ClaimType.FEEDBACK_APPLIED, "Your job-specific feedback excludes this opportunity.", null, null, List.of()));
                continue;
            }
            var evidence = new ArrayList<EvidenceReference>();
            evidence.add(reference(job, reason.field()));
            if (reason.field().equals("compensation") && fact(job, "maxCompensation") != null) {
                if (reason.state() == Eligibility.State.FAIL && evidence.getFirst().verificationStatus() == Verification.FIELD_MISSING) {
                    evidence.clear();
                }
                evidence.add(reference(job, "maxCompensation"));
            }
            if (reason.code().equals("COMPANY_EXCEPTION_THRESHOLD")) evidence.add(reference(job, "companyType"));
            if (reason.code().equals("SOURCE_CONFLICT") && reason.field().equals("minYears") && fact(job, "maxYears") != null) {
                evidence.add(reference(job, "maxYears"));
            }
            if (reason.state() != Eligibility.State.UNKNOWN && evidence.stream().anyMatch(ref -> ref.verificationStatus() != Verification.VERIFIED)) {
                continue;
            }
            claims.add(claim(claims, type(reason), describe(job, reason, evidence), reason.field(), reason.preferenceField(), List.copyOf(evidence)));
        }
        if (decision.outcome() == Eligibility.Outcome.ACCEPTED) {
            var skills = job.details().facts().skills();
            if (skills != null && candidate.skills() != null && !Eligibility.disputed(job.details().facts(), "skills")) {
                var overlap = candidate.skills().stream().filter(skills::contains).distinct().limit(4).toList();
                if (!overlap.isEmpty()) claims.add(claim(claims, ClaimType.SKILL_OVERLAP, "Listed skills overlap with your profile in "
                        + String.join(", ", overlap) + ".", "skills", Field.SKILL, List.of(reference(job, "skills"))));
            }
            addListingFact(job, claims, "role");
        }
        String summary = switch (decision.outcome()) {
            case ACCEPTED -> "Accepted. The required checks evaluated for this posting were satisfied.";
            case REJECTED -> "Rejected. At least one required check failed.";
            case NEEDS_VERIFICATION -> "Needs verification. One or more required checks could not be confirmed.";
        };
        return new Explanation(VERSION, summary, List.copyOf(claims));
    }

    /** Only a canonical rendering of the recorded checks and exact snapshots is supported. */
    public boolean verify(JobData.View job, Eligibility.CandidateFacts candidate, Eligibility.Decision decision, Explanation proposed) {
        if (proposed == null) return false;
        JsonNode expected = mapper.valueToTree(generate(job, candidate, decision));
        JsonNode actual = mapper.valueToTree(proposed);
        return expected.equals((first, second) -> first.isNumber() && second.isNumber()
                ? first.decimalValue().compareTo(second.decimalValue()) : first.equals(second) ? 0 : 1, actual);
    }

    private void addListingFact(JobData.View job, List<Claim> claims, String field) {
        if (claims.stream().anyMatch(claim -> field.equals(claim.jobField()))) return;
        var evidence = reference(job, field);
        if (evidence.verificationStatus() != Verification.VERIFIED) return;
        claims.add(claim(claims, ClaimType.LISTING_FACT, "The posting lists the " + display(fact(job, field)) + " role.",
                field, null, List.of(evidence)));
    }

    private Claim claim(List<Claim> claims, ClaimType type, String text, String field, Field preferenceField,
                        List<EvidenceReference> evidence) {
        return new Claim("claim-" + (claims.size() + 1), type, text, field, preferenceField, evidence);
    }

    private ClaimType type(Eligibility.Reason reason) {
        if (reason.state() == Eligibility.State.UNKNOWN) return ClaimType.NEEDS_VERIFICATION;
        if (reason.state() == Eligibility.State.PASS && reason.code().equals("COMPANY_EXCEPTION_THRESHOLD")) return ClaimType.CONDITIONAL_EXCEPTION;
        if (Boolean.TRUE.equals(reason.mandatory())) {
            return reason.state() == Eligibility.State.PASS ? ClaimType.REQUIREMENT_MET : ClaimType.REQUIREMENT_FAILED;
        }
        return reason.state() == Eligibility.State.PASS ? ClaimType.PREFERENCE_MATCH : ClaimType.PREFERENCE_MISMATCH;
    }

    private String describe(JobData.View job, Eligibility.Reason reason, List<EvidenceReference> evidence) {
        String subject = label(reason.field());
        if (evidence.stream().anyMatch(ref -> ref.verificationStatus() == Verification.FIELD_DISPUTED)) {
            return "The posting has conflicting information about " + subject + ".";
        }
        if (reason.code().equals("JOB_STALE")) return "The source verification had expired at the time of this run.";
        if (reason.code().equals("JOB_NOT_YET_POSTED")) return "The recorded posting time was after the time of this run.";
        if (reason.code().equals("JOB_EXPIRED")) return "The posting expired before or at the time of this run.";
        if (reason.code().equals("JOB_BEFORE_EXPIRATION")) return "The recorded expiry was after the time of this run.";
        if (reason.code().equals("SOURCE_VERIFICATION_CURRENT")) return "The source verification was still current at the time of this run.";
        if (reason.state() == Eligibility.State.UNKNOWN) {
            if (evidence.stream().allMatch(ref -> ref.verificationStatus() == Verification.FIELD_MISSING)) {
                return "The record does not disclose " + subject + ".";
            }
            return "The available information does not confirm " + subject + " for this candidate.";
        }
        if (reason.code().equals("COMPANY_EXCEPTION_THRESHOLD") && reason.state() == Eligibility.State.PASS) {
            return "Recorded compensation of " + display(fact(job, "compensation")) + " qualifies this company category for your exception.";
        }
        if (reason.code().equals("MINIMUM_COMPENSATION") && reason.state() == Eligibility.State.PASS) {
            return "Recorded compensation of " + display(fact(job, "compensation")) + " meets your minimum.";
        }
        if (reason.code().equals("EXCLUDED_PREFERENCE")) {
            return reason.state() == Eligibility.State.FAIL ? "The recorded " + subject + " matches your exclusion."
                    : "The recorded " + subject + " is outside your exclusion.";
        }
        if (!Boolean.TRUE.equals(reason.mandatory())) {
            return "The recorded " + subject + (reason.state() == Eligibility.State.PASS ? " matches" : " differs from") + " a flexible preference.";
        }
        return "The recorded " + subject + (reason.state() == Eligibility.State.PASS ? " satisfies" : " fails") + " a required check.";
    }

    private EvidenceReference reference(JobData.View job, String field) {
        var source = job.details().source();
        var value = fact(job, field);
        var status = Eligibility.disputed(job.details().facts(), field) ? Verification.FIELD_DISPUTED
                : value == null ? Verification.FIELD_MISSING : Verification.VERIFIED;
        return new EvidenceReference(field, value == null ? JsonNodeFactory.instance.nullNode() : mapper.valueToTree(value),
                job.id(), source.name(), source.externalId(), job.contentHash() + "@" + job.updatedAt(), status);
    }

    private Object fact(JobData.View job, String field) {
        var facts = job.details().facts();
        var conditions = facts.conditions();
        return switch (field) {
            case "role" -> facts.role();
            case "employmentType" -> facts.employmentType();
            case "companyType" -> facts.companyType();
            case "experienceLevel" -> facts.experienceLevel();
            case "minYears" -> facts.minYears();
            case "maxYears" -> facts.maxYears();
            case "compensation" -> facts.compensation();
            case "maxCompensation" -> conditions == null ? null : conditions.maxCompensation();
            case "location" -> facts.location();
            case "workMode" -> facts.workMode();
            case "industry" -> facts.industry();
            case "company" -> facts.company();
            case "skills" -> facts.skills();
            case "requiredSkills" -> conditions == null ? null : conditions.requiredSkills();
            case "remoteRegions" -> conditions == null ? null : conditions.remoteRegions();
            case "workAuthorizationRegions" -> conditions == null ? null : conditions.workAuthorizationRegions();
            case "expiresAt" -> facts.expiresAt() == null ? null : facts.expiresAt().toString();
            case "postedAt" -> facts.postedAt() == null ? null : facts.postedAt().toString();
            case "verifiedUntil" -> conditions == null || conditions.verifiedUntil() == null ? null : conditions.verifiedUntil().toString();
            default -> throw new IllegalArgumentException("Unsupported evidence field");
        };
    }

    private String display(Object value) {
        if (value instanceof Money amount) {
            return amount.currency() + " " + amount.amount().stripTrailingZeros().toPlainString() + " "
                    + amount.period().name().toLowerCase(Locale.ROOT) + " " + display(amount.kind());
        }
        return value.toString().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    private String label(String field) {
        return switch (field) {
            case "employmentType" -> "employment type";
            case "companyType" -> "company category";
            case "experienceLevel" -> "experience level";
            case "minYears" -> "minimum experience";
            case "maxYears" -> "maximum experience";
            case "workMode" -> "work mode";
            case "requiredSkills" -> "required skills";
            case "remoteRegions" -> "remote region eligibility";
            case "workAuthorizationRegions" -> "work authorization";
            case "expiresAt" -> "expiry";
            case "verifiedUntil" -> "source verification";
            default -> field;
        };
    }
}
