package com.verifiai.recommendation;

import com.verifiai.job.JobData;
import com.verifiai.job.JobFacts.*;
import com.verifiai.preference.Preferences.*;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static com.verifiai.recommendation.Eligibility.Outcome.*;
import static org.assertj.core.api.Assertions.assertThat;

class EligibilityTest {
    private static final Instant NOW = Instant.parse("2026-12-01T00:00:00Z");
    private final Eligibility eligibility = new Eligibility();

    @Test void hardConstraintsTakePrecedenceOverUnknownFacts() {
        assertThat(decide(facts(5, Employment.INTERNSHIP, CompanyType.PRODUCT, null, null))).isEqualTo(REJECTED);
        assertThat(decide(facts(0, Employment.FULL_TIME, CompanyType.PRODUCT, null, null))).isEqualTo(REJECTED);
        assertThat(decide(facts(0, Employment.INTERNSHIP, CompanyType.PRODUCT, money(40000), NOW))).isEqualTo(REJECTED);
    }

    @Test void unknownCompensationCompanyAndExperienceStayUncertain() {
        assertThat(decide(facts(0, Employment.INTERNSHIP, CompanyType.PRODUCT, null, null))).isEqualTo(NEEDS_VERIFICATION);
        assertThat(decide(facts(null, Employment.INTERNSHIP, CompanyType.PRODUCT, money(40000), null))).isEqualTo(NEEDS_VERIFICATION);
        assertThat(decide(facts(0, Employment.INTERNSHIP, null, money(40000), null))).isEqualTo(NEEDS_VERIFICATION);
    }

    @Test void exceptionAndPeriodConversionUseExactAmountsAndPayKind() {
        assertThat(decide(facts(0, Employment.INTERNSHIP, CompanyType.SERVICE, money(30000), null))).isEqualTo(REJECTED);
        assertThat(decide(facts(0, Employment.INTERNSHIP, CompanyType.SERVICE, money(60000), null))).isEqualTo(ACCEPTED);
        assertThat(decide(facts(0, Employment.INTERNSHIP, CompanyType.SERVICE, money(50000), null))).isEqualTo(ACCEPTED);
        assertThat(decide(facts(0, Employment.INTERNSHIP, CompanyType.PRODUCT,
                new Money(BigDecimal.valueOf(480000), Currency.INR, Period.ANNUAL, PayKind.STIPEND), null))).isEqualTo(ACCEPTED);
        assertThat(decide(facts(0, Employment.INTERNSHIP, CompanyType.PRODUCT,
                new Money(BigDecimal.valueOf(480000), Currency.INR, Period.ANNUAL, PayKind.CTC), null))).isEqualTo(NEEDS_VERIFICATION);
    }

    @Test void compensationRangesAndConflictingUnitsAreConservative() {
        var threshold = new Rule(Field.COMPENSATION, Strength.REQUIRED, List.of(), money(40000));
        var rules = List.of(threshold);
        var candidate = new Eligibility.CandidateFacts(BigDecimal.ZERO, List.of("java"), "IN", List.of("IN"));
        var job = facts(0, Employment.INTERNSHIP, CompanyType.PRODUCT, money(35000), null);
        assertThat(eligibility.validate(candidate, rules, withConditions(job, new JobData.Conditions(money(45000), null, null, null,
                null, null, null)), NOW).outcome()).isEqualTo(NEEDS_VERIFICATION);
        assertThat(eligibility.validate(candidate, rules, withConditions(job, new JobData.Conditions(money(39999), null, null, null,
                null, null, null)), NOW).outcome()).isEqualTo(REJECTED);
        assertThat(eligibility.validate(candidate, rules, withConditions(job, new JobData.Conditions(
                new Money(BigDecimal.valueOf(600000), Currency.INR, Period.ANNUAL, PayKind.STIPEND), null, null, null,
                null, null, null)), NOW).outcome()).isEqualTo(NEEDS_VERIFICATION);
        var foreign = facts(0, Employment.INTERNSHIP, CompanyType.PRODUCT,
                new Money(BigDecimal.valueOf(50000), Currency.USD, Period.MONTHLY, PayKind.STIPEND), null);
        assertThat(eligibility.validate(candidate, rules, foreign, NOW).outcome()).isEqualTo(NEEDS_VERIFICATION);
    }

    @Test void remoteGeographyAuthorizationAndRequiredSkillsAreIndependentChecks() {
        var candidate = new Eligibility.CandidateFacts(BigDecimal.ZERO, List.of("java", "sql"), "IN", List.of("IN"));
        var remote = new Rule(Field.REMOTE_WORK, Strength.REQUIRED, List.of("REMOTE"), null);
        var job = new JobData.Facts("backend intern", "fictional", "java", Role.BACKEND, Employment.INTERNSHIP, CompanyType.PRODUCT,
                null, "bengaluru", WorkMode.REMOTE, Level.ENTRY_LEVEL, BigDecimal.ZERO,
                null, money(40000), List.of("java"), NOW.minusSeconds(1), null);
        assertThat(eligibility.validate(candidate, List.of(remote), job, NOW).outcome()).isEqualTo(NEEDS_VERIFICATION);
        var sufficient = withConditions(job, new JobData.Conditions(null, List.of("IN"), List.of("IN"), List.of("java", "sql"), null, null, null));
        assertThat(eligibility.validate(candidate, List.of(remote), sufficient, NOW).outcome()).isEqualTo(ACCEPTED);
        var blocked = withConditions(job, new JobData.Conditions(null, List.of("US"), List.of("US"), List.of("spring boot"), null, null, null));
        var rejected = eligibility.validate(candidate, List.of(remote), blocked, NOW);
        assertThat(rejected.outcome()).isEqualTo(REJECTED);
        assertThat(rejected.reasons()).filteredOn(reason -> reason.state() == Eligibility.State.FAIL)
                .extracting(Eligibility.Reason::code)
                .containsExactlyInAnyOrder("REMOTE_REGION_ELIGIBILITY", "REQUIRED_JOB_SKILLS", "WORK_AUTHORIZATION");
        var worldwide = withConditions(job, new JobData.Conditions(null, List.of(), null, null, null, null, null));
        assertThat(eligibility.validate(candidate, List.of(remote), worldwide, NOW).reasons())
                .anyMatch(reason -> reason.state() == Eligibility.State.NOT_APPLICABLE && reason.code().equals("REMOTE_REGION_ELIGIBILITY"));
    }

    @Test void staleDisputedAndFlexibleRequirementsRemainDistinct() {
        var job = facts(5, Employment.INTERNSHIP, CompanyType.PRODUCT, money(40000), null);
        var alternateLocation = new Rule(Field.LOCATION, Strength.PREFERRED, List.of("pune"), null);
        var flexible = withConditions(job, new JobData.Conditions(null, null, null, null, true, null, null));
        var decision = eligibility.validate(BigDecimal.ZERO, List.of(alternateLocation), flexible, NOW);
        assertThat(decision.outcome()).isEqualTo(ACCEPTED);
        assertThat(decision.reasons()).anyMatch(reason -> reason.state() == Eligibility.State.FAIL && !reason.mandatory());
        var stale = withConditions(flexible, new JobData.Conditions(null, null, null, null, true, NOW, List.of(JobData.DisputedField.EMPLOYMENT_TYPE)));
        var type = new Rule(Field.EMPLOYMENT_TYPE, Strength.REQUIRED, List.of("INTERNSHIP"), null);
        var uncertain = eligibility.validate(BigDecimal.ZERO, List.of(type), stale, NOW);
        assertThat(uncertain.outcome()).isEqualTo(NEEDS_VERIFICATION);
        assertThat(uncertain.reasons()).filteredOn(reason -> reason.state() == Eligibility.State.UNKNOWN)
                .extracting(Eligibility.Reason::code).containsExactly("JOB_STALE", "SOURCE_CONFLICT");
    }

    @Test void futurePostingAndDisputedHybridGeographyAreNotAccepted() {
        var job = facts(0, Employment.INTERNSHIP, CompanyType.PRODUCT, money(40000), null);
        assertThat(eligibility.validate(BigDecimal.ZERO, List.of(), job, job.postedAt().minusSeconds(1)).reasons())
                .anyMatch(reason -> reason.code().equals("JOB_NOT_YET_POSTED") && reason.state() == Eligibility.State.FAIL);
        assertThat(eligibility.validate(BigDecimal.ZERO, List.of(), job, job.postedAt()).outcome()).isEqualTo(ACCEPTED);
        var disputed = withConditions(job, new JobData.Conditions(null, null, null, null, null, null,
                List.of(JobData.DisputedField.REMOTE_REGIONS)));
        var decision = eligibility.validate(BigDecimal.ZERO, List.of(), disputed, NOW);
        assertThat(decision.outcome()).isEqualTo(NEEDS_VERIFICATION);
        assertThat(decision.reasons()).anyMatch(reason -> reason.code().equals("REMOTE_REGION_ELIGIBILITY")
                && reason.state() == Eligibility.State.UNKNOWN);
    }

    private static JobData.Facts withConditions(JobData.Facts facts, JobData.Conditions conditions) {
        return new JobData.Facts(facts.title(), facts.company(), facts.description(), facts.role(), facts.employmentType(), facts.companyType(),
                facts.industry(), facts.location(), facts.workMode(), facts.experienceLevel(), facts.minYears(), facts.maxYears(),
                facts.compensation(), facts.skills(), facts.postedAt(), facts.expiresAt(), conditions);
    }

    private Eligibility.Outcome decide(JobData.Facts facts) {
        var rules = List.of(new Rule(Field.EMPLOYMENT_TYPE, Strength.REQUIRED, List.of("INTERNSHIP"), null),
                new Rule(Field.COMPENSATION, Strength.REQUIRED, List.of(), money(25000)),
                new Rule(Field.COMPANY_TYPE, Strength.CONDITIONAL, List.of("SERVICE"), money(50000)));
        return eligibility.validate(BigDecimal.ZERO, rules, facts, NOW).outcome();
    }

    private static Money money(int amount) { return new Money(BigDecimal.valueOf(amount), Currency.INR, Period.MONTHLY, PayKind.STIPEND); }

    private static JobData.Facts facts(Integer years, Employment employment, CompanyType company, Money pay, Instant expiry) {
        return new JobData.Facts("backend intern", "fictional", "java", Role.BACKEND, employment, company,
                null, "bengaluru", WorkMode.HYBRID, Level.ENTRY_LEVEL, years == null ? null : BigDecimal.valueOf(years),
                null, pay, List.of("java"), NOW.minusSeconds(1), expiry);
    }
}
