package com.verifiai.recommendation;

import com.verifiai.job.JobData;
import com.verifiai.job.JobFacts.Money;
import com.verifiai.job.JobFacts.Match;
import com.verifiai.job.JobFacts.WorkMode;
import com.verifiai.preference.Preferences.Field;
import com.verifiai.preference.Preferences.Rule;
import com.verifiai.preference.Preferences.Strength;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Component
public class Eligibility {
    public static final String VERSION = "eligibility-v3";
    public enum Outcome { ACCEPTED, REJECTED, NEEDS_VERIFICATION }
    public enum State { PASS, FAIL, UNKNOWN, NOT_APPLICABLE }
    public record CandidateFacts(BigDecimal experienceYears, List<String> skills, String region, List<String> workAuthorizations) { }
    public record Reason(String code, String field, String recordedValue, Match match, State state,
                         Field preferenceField, Boolean mandatory, String expectedValue) {
        public Reason(String code, String field, String recordedValue, Match match) {
            this(code, field, recordedValue, match, stateOf(match), null, true, null);
        }
    }
    public record Decision(Outcome outcome, List<Reason> reasons) { }

    public Decision validate(BigDecimal years, List<Rule> rules, JobData.Facts facts, Instant asOf) {
        return validate(new CandidateFacts(years, null, null, null), rules, facts, asOf);
    }

    public Decision validate(CandidateFacts candidate, List<Rule> rules, JobData.Facts facts, Instant asOf) {
        var reasons = new ArrayList<Reason>();
        if (facts.postedAt() != null && facts.postedAt().isAfter(asOf)) {
            reasons.add(check("JOB_NOT_YET_POSTED", "postedAt", facts.postedAt(), State.FAIL, null, true, asOf));
        }
        reasons.add(expiration(facts, asOf));
        experience(candidate.experienceYears(), facts, reasons);
        workEligibility(candidate, rules, facts, reasons);
        var conditions = facts.conditions();
        if (conditions != null && conditions.verifiedUntil() != null) {
            boolean stale = !conditions.verifiedUntil().isAfter(asOf);
            reasons.add(check(stale ? "JOB_STALE" : "SOURCE_VERIFICATION_CURRENT", "verifiedUntil", conditions.verifiedUntil(),
                    stale ? State.UNKNOWN : State.PASS, null, true, null));
        }
        rules.stream().map(rule -> test(rule, facts)).forEach(reasons::add);
        return aggregate(reasons);
    }

    public Decision suppressed() {
        return aggregate(List.of(check("FEEDBACK_JOB_SUPPRESSED", null, null, State.FAIL, null, true, null)));
    }

    private Decision aggregate(List<Reason> reasons) {
        var mandatory = reasons.stream().filter(reason -> Boolean.TRUE.equals(reason.mandatory())).toList();
        Outcome outcome = mandatory.stream().anyMatch(reason -> reason.state() == State.FAIL) ? Outcome.REJECTED
                : mandatory.stream().anyMatch(reason -> reason.state() == State.UNKNOWN) ? Outcome.NEEDS_VERIFICATION : Outcome.ACCEPTED;
        return new Decision(outcome, List.copyOf(reasons));
    }

    private Reason expiration(JobData.Facts facts, Instant asOf) {
        var expiry = facts.expiresAt();
        if (disputed(facts, "expiresAt")) return check("SOURCE_CONFLICT", "expiresAt", expiry, State.UNKNOWN, null, true, null);
        if (expiry == null) return check("EXPIRATION_UNSPECIFIED", "expiresAt", null, State.NOT_APPLICABLE, null, false, null);
        return check(expiry.isAfter(asOf) ? "JOB_BEFORE_EXPIRATION" : "JOB_EXPIRED", "expiresAt", expiry,
                expiry.isAfter(asOf) ? State.PASS : State.FAIL, null, true, null);
    }

    private void experience(BigDecimal years, JobData.Facts facts, List<Reason> reasons) {
        boolean mandatory = facts.conditions() == null || !Boolean.TRUE.equals(facts.conditions().experiencePreferred());
        if (disputed(facts, "minYears") || (facts.minYears() != null && facts.maxYears() != null
                && facts.minYears().compareTo(facts.maxYears()) > 0)) {
            reasons.add(check("SOURCE_CONFLICT", "minYears", facts.minYears(), State.UNKNOWN, Field.EXPERIENCE_LEVEL, mandatory, years));
            return;
        }
        State minimum = years == null || facts.minYears() == null ? State.UNKNOWN
                : years.compareTo(facts.minYears()) >= 0 ? State.PASS : State.FAIL;
        reasons.add(check(minimum == State.UNKNOWN ? "EXPERIENCE_UNDISCLOSED" : "MINIMUM_EXPERIENCE", "minYears",
                facts.minYears(), minimum, Field.EXPERIENCE_LEVEL, mandatory, years));
        if (facts.maxYears() != null) {
            State maximum = years == null ? State.UNKNOWN : years.compareTo(facts.maxYears()) <= 0 ? State.PASS : State.FAIL;
            reasons.add(check("MAXIMUM_EXPERIENCE", "maxYears", facts.maxYears(), maximum, Field.EXPERIENCE_LEVEL, mandatory, years));
        }
    }

    private void workEligibility(CandidateFacts candidate, List<Rule> rules, JobData.Facts facts, List<Reason> reasons) {
        var conditions = facts.conditions();
        var remoteRegions = conditions == null ? null : conditions.remoteRegions();
        boolean disputedRemoteRegions = disputed(facts, "remoteRegions");
        if (facts.workMode() == WorkMode.REMOTE || (facts.workMode() == WorkMode.HYBRID && (remoteRegions != null || disputedRemoteRegions))) {
            boolean remoteRequired = rules.stream().anyMatch(rule -> rule.field() == Field.REMOTE_WORK && rule.strength() == Strength.REQUIRED);
            if (remoteRegions != null || remoteRequired || disputedRemoteRegions) {
                State result = State.UNKNOWN;
                if (!disputedRemoteRegions && remoteRegions != null) {
                    if (remoteRegions.isEmpty()) result = State.NOT_APPLICABLE;
                    else if (candidate.region() != null) result = remoteRegions.contains(candidate.region()) ? State.PASS : State.FAIL;
                }
                reasons.add(check("REMOTE_REGION_ELIGIBILITY", "remoteRegions", remoteRegions, result,
                        Field.REMOTE_WORK, true, candidate.region()));
            }
        }
        if (conditions == null) return;
        var required = conditions.requiredSkills();
        if (required != null && !required.isEmpty()) {
            State result = candidate.skills() == null || disputed(facts, "skills") ? State.UNKNOWN
                    : candidate.skills().containsAll(required) ? State.PASS : State.FAIL;
            reasons.add(check("REQUIRED_JOB_SKILLS", "requiredSkills", required, result, Field.SKILL, true, candidate.skills()));
        }
        var authorization = conditions.workAuthorizationRegions();
        if ((authorization != null && !authorization.isEmpty()) || disputed(facts, "workAuthorizationRegions")) {
            State result = candidate.workAuthorizations() == null || authorization == null || disputed(facts, "workAuthorizationRegions")
                    ? State.UNKNOWN : authorization.stream().anyMatch(candidate.workAuthorizations()::contains) ? State.PASS : State.FAIL;
            reasons.add(check("WORK_AUTHORIZATION", "workAuthorizationRegions", authorization, result, null, true, candidate.workAuthorizations()));
        }
    }

    public boolean preferredMatch(Rule rule, JobData.Facts facts) {
        return test(rule, facts).state() == State.PASS;
    }

    private Reason test(Rule rule, JobData.Facts facts) {
        if (rule.strength() == Strength.CONDITIONAL) {
            if (facts.companyType() == null || disputed(facts, "companyType")) {
                return check("COMPANY_CATEGORY_UNKNOWN", "companyType", facts.companyType(), State.UNKNOWN, rule.field(), true, rule.values());
            }
            if (rule.values().contains(facts.companyType().name())) {
                return check("COMPANY_EXCEPTION_THRESHOLD", "compensation", facts.compensation(), compensation(facts, rule.compensation()),
                        rule.field(), true, rule.compensation());
            }
            return check("COMPANY_EXCEPTION_NOT_APPLICABLE", "companyType", facts.companyType(), State.NOT_APPLICABLE,
                    rule.field(), true, rule.values());
        }
        boolean mandatory = rule.strength() != Strength.PREFERRED;
        if (rule.field() == Field.COMPENSATION) {
            return check("MINIMUM_COMPENSATION", "compensation", facts.compensation(), compensation(facts, rule.compensation()),
                    rule.field(), mandatory, rule.compensation());
        }
        String field;
        Object recorded;
        switch (rule.field()) {
            case ROLE -> { field = "role"; recorded = facts.role(); }
            case EMPLOYMENT_TYPE -> { field = "employmentType"; recorded = facts.employmentType(); }
            case SKILL -> { field = "skills"; recorded = facts.skills(); }
            case EXPERIENCE_LEVEL -> { field = "experienceLevel"; recorded = facts.experienceLevel(); }
            case LOCATION -> { field = "location"; recorded = facts.location(); }
            case REMOTE_WORK -> { field = "workMode"; recorded = facts.workMode(); }
            case COMPANY_TYPE -> { field = "companyType"; recorded = facts.companyType(); }
            case INDUSTRY -> { field = "industry"; recorded = facts.industry(); }
            case COMPANY -> { field = "company"; recorded = facts.company(); }
            default -> throw new IllegalStateException("Unexpected preference field");
        }
        if (recorded == null || disputed(facts, field)) return check(disputed(facts, field) ? "SOURCE_CONFLICT" : "PREFERENCE_FACT_UNKNOWN",
                field, recorded, State.UNKNOWN, rule.field(), mandatory, rule.values());
        boolean matches = recorded instanceof List<?> values ? values.stream().anyMatch(rule.values()::contains)
                : rule.values().contains(recorded.toString());
        boolean satisfied = rule.strength() == Strength.EXCLUDED ? !matches : matches;
        return check(rule.strength().name() + "_PREFERENCE", field, recorded, satisfied ? State.PASS : State.FAIL,
                rule.field(), mandatory, rule.values());
    }

    public static boolean disputed(JobData.Facts facts, String field) {
        var conditions = facts.conditions();
        if (conditions == null || conditions.disputedFields() == null) return false;
        var canonicalField = switch (field) {
            case "maxYears" -> "minYears";
            case "maxCompensation" -> "compensation";
            case "requiredSkills" -> "skills";
            default -> field;
        };
        return conditions.disputedFields().stream().anyMatch(dispute -> dispute.field().equals(canonicalField));
    }

    private State compensation(JobData.Facts facts, Money threshold) {
        if (disputed(facts, "compensation")) return State.UNKNOWN;
        var minimum = facts.compensation();
        var maximum = facts.conditions() == null ? null : facts.conditions().maxCompensation();
        if (minimum != null && maximum != null && (!minimum.comparableTo(maximum) || minimum.period() != maximum.period()
                || minimum.amount().compareTo(maximum.amount()) > 0)) return State.UNKNOWN;
        if (minimum != null && minimum.meets(threshold) == Match.YES) return State.PASS;
        if (maximum != null) return maximum.meets(threshold) == Match.NO ? State.FAIL : State.UNKNOWN;
        return minimum == null ? State.UNKNOWN : stateOf(minimum.meets(threshold));
    }

    private static Reason check(String code, String field, Object recorded, State state, Field preferenceField,
                                boolean mandatory, Object expected) {
        Match match = switch (state) {
            case PASS, NOT_APPLICABLE -> Match.YES;
            case FAIL -> Match.NO;
            case UNKNOWN -> Match.UNKNOWN;
        };
        return new Reason(code, field, recorded == null ? null : recorded.toString(), match, state, preferenceField,
                mandatory, expected == null ? null : expected.toString());
    }

    private static State stateOf(Match match) {
        return switch (match) {
            case YES -> State.PASS;
            case NO -> State.FAIL;
            case UNKNOWN -> State.UNKNOWN;
        };
    }
}
