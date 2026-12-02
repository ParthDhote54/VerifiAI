package com.verifiai.recommendation;

import com.verifiai.integration.AiContracts;
import com.verifiai.job.JobData;
import com.verifiai.preference.Preferences;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Shared document, query and deterministic ranking inputs for recommendations and evaluation. */
public final class RecommendationSignals {
    private RecommendationSignals() { }

    public static AiContracts.SearchJob job(Eligibility eligibility, List<String> skills, List<Preferences.Rule> rules,
                                            JobData.View job, Instant asOf, boolean roleAware) {
        var facts = job.details().facts();
        double overlap = facts.skills() == null ? 0 : fraction(skills.stream().filter(facts.skills()::contains).count(), skills.size());
        var preferred = rules.stream().filter(rule -> rule.strength() == Preferences.Strength.PREFERRED).toList();
        double preference = fraction(preferred.stream().filter(rule -> eligibility.preferredMatch(rule, facts)).count(), preferred.size());
        double freshness = facts.postedAt() == null ? 0 : Math.clamp(1 - Duration.between(facts.postedAt(), asOf).toDays() / 90.0, 0.0, 1.0);
        var preferredRoles = preferred.stream().filter(rule -> rule.field() == Preferences.Field.ROLE).flatMap(rule -> rule.values().stream()).toList();
        Double role = preferredRoles.isEmpty() || !roleAware ? null
                : facts.role() != null && preferredRoles.contains(facts.role().name()) ? 1.0 : 0.0;
        return new AiContracts.SearchJob(ref(job), overlap, preference, freshness, role);
    }

    public static AiContracts.Document document(JobData.View job) {
        var facts = job.details().facts();
        String text = Stream.of(facts.title(), terms(facts.role()), terms(facts.employmentType()), facts.industry(),
                        facts.location(), facts.description(), facts.skills() == null ? null : String.join(" ", facts.skills()))
                .filter(Objects::nonNull).collect(Collectors.joining(" "));
        return new AiContracts.Document(job.id(), job.contentHash(), bounded(text, 8000));
    }

    public static AiContracts.JobRef ref(JobData.View job) { return new AiContracts.JobRef(job.id(), job.contentHash()); }

    public static String query(List<Preferences.Rule> rules, List<String> skills) {
        var queryTerms = new LinkedHashSet<String>();
        rules.stream().filter(rule -> rule.strength() == Preferences.Strength.REQUIRED || rule.strength() == Preferences.Strength.PREFERRED)
                .filter(rule -> switch (rule.field()) { case ROLE, EMPLOYMENT_TYPE, SKILL, INDUSTRY -> true; default -> false; })
                .flatMap(rule -> rule.values().stream()).map(RecommendationSignals::terms).forEach(queryTerms::add);
        queryTerms.addAll(skills);
        return bounded(String.join(" ", queryTerms), 1000);
    }

    private static double fraction(long numerator, int denominator) { return denominator == 0 ? 0 : (double) numerator / denominator; }

    private static String terms(Object value) { return value == null ? null : value.toString().toLowerCase(Locale.ROOT).replace('_', ' '); }

    private static String bounded(String text, int limit) {
        return text.substring(0, text.offsetByCodePoints(0, Math.min(limit, text.codePointCount(0, text.length()))));
    }
}
