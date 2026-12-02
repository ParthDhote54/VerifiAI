package com.verifiai.preference;

import com.verifiai.common.ApiException;
import com.verifiai.common.Text;
import com.verifiai.job.JobFacts.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.util.*;

public final class Preferences {
    private Preferences() { }

    public enum Field { ROLE, EMPLOYMENT_TYPE, SKILL, EXPERIENCE_LEVEL, COMPENSATION, LOCATION, REMOTE_WORK, COMPANY_TYPE, INDUSTRY, COMPANY }
    public enum Strength { REQUIRED, PREFERRED, EXCLUDED, CONDITIONAL }
    public enum Kind { ADD, UPDATE, REMOVE, REPLACE, CLARIFY }

    public record Rule(@NotNull Field field, @NotNull Strength strength,
                       @NotNull @Size(max = 16) List<@NotBlank @Size(max = 80) String> values,
                       @Valid Money compensation) { }
    public record Operation(@NotNull Kind kind, @Valid Rule rule,
                            @NotBlank @Size(max = 500) String evidence) { }
    public record State(long version, List<Rule> rules, List<String> clarifications) { }
    public record Message(@NotNull @PositiveOrZero Long expectedVersion, @NotBlank @Size(max = 3000) String message) { }
    public record StructuredUpdate(@NotNull @PositiveOrZero Long expectedVersion,
                                   @NotEmpty @Size(max = 24) List<@NotNull @Valid Operation> operations) { }
    public record ExtractionRequest(String message, long version, List<Rule> rules, List<String> context) { }
    public record Extraction(@NotNull @Size(max = 24) List<@NotNull @Valid Operation> operations,
                             @NotNull @Size(max = 8) List<@NotBlank @Size(max = 240) String> clarifications,
                             @Size(max = 160) String providerModel) {
        public Extraction(List<Operation> operations, List<String> clarifications) {
            this(operations, clarifications, null);
        }
    }

    public static List<Rule> apply(List<Rule> current, List<Operation> operations) {
        var result = new LinkedHashMap<Key, Rule>();
        current.forEach(rule -> result.put(new Key(rule.field(), rule.strength()), rule));
        for (Operation operation : operations) {
            if (operation.rule() == null || operation.kind() == Kind.CLARIFY) throw ApiException.invalid("Operation requires a rule");
            Rule incoming = normalize(operation.rule(), operation.kind() == Kind.REMOVE);
            var key = new Key(incoming.field(), incoming.strength());
            Rule previous = result.get(key);
            switch (operation.kind()) {
                case ADD -> {
                    if (previous != null && !sameMoney(previous.compensation(), incoming.compensation())) {
                        throw ApiException.invalid("Use an update to change a compensation threshold");
                    }
                    var values = new TreeSet<>(incoming.values());
                    if (previous != null) values.addAll(previous.values());
                    if (values.size() > 16) throw ApiException.invalid("Preference group exceeds 16 values");
                    result.put(key, new Rule(incoming.field(), incoming.strength(), List.copyOf(values), incoming.compensation()));
                }
                case UPDATE -> {
                    if (previous == null) throw ApiException.invalid("Preference group does not exist");
                    result.put(key, incoming);
                }
                case REPLACE -> result.put(key, incoming);
                case REMOVE -> {
                    if (previous == null || incoming.values().isEmpty()) {
                        result.remove(key);
                    } else {
                        var remaining = previous.values().stream().filter(value -> !incoming.values().contains(value)).toList();
                        if (remaining.isEmpty()) result.remove(key);
                        else result.put(key, new Rule(previous.field(), previous.strength(), remaining, previous.compensation()));
                    }
                }
                case CLARIFY -> throw new IllegalStateException("Clarifications are handled before applying rules");
            }
        }
        for (Field field : Field.values()) {
            Rule required = result.get(new Key(field, Strength.REQUIRED));
            Rule excluded = result.get(new Key(field, Strength.EXCLUDED));
            Rule conditional = result.get(new Key(field, Strength.CONDITIONAL));
            if (required != null && excluded != null && excluded.values().containsAll(required.values())) {
                throw ApiException.invalid("Required and excluded preferences conflict for " + field);
            }
            if (excluded != null && conditional != null && conditional.values().stream().anyMatch(excluded.values()::contains)) {
                throw ApiException.invalid("A company category cannot have an unconditional and conditional exclusion");
            }
        }
        return List.copyOf(result.values());
    }

    private static boolean sameMoney(Money first, Money other) {
        if (first == null || other == null) return first == other;
        return first.currency() == other.currency() && first.period() == other.period() && first.kind() == other.kind()
                && first.amount().compareTo(other.amount()) == 0;
    }

    private static Rule normalize(Rule rule, boolean removing) {
        Field field = rule.field();
        Strength strength = rule.strength();
        if (strength == Strength.CONDITIONAL && field != Field.COMPANY_TYPE) {
            throw ApiException.invalid("Only company categories support conditional exclusions");
        }
        if (removing && rule.compensation() != null) throw ApiException.invalid("Removal cannot carry compensation");
        var values = field == Field.SKILL ? Text.skills(rule.values()) : rule.values().stream()
                .map(value -> normalizeValue(field, value)).distinct().sorted().toList();
        if (field == Field.COMPENSATION) {
            if (strength == Strength.EXCLUDED || !values.isEmpty() || (!removing && rule.compensation() == null)) {
                throw ApiException.invalid("Compensation requires a preferred or required minimum with period and kind");
            }
        } else if ((!removing && values.isEmpty()) || (strength == Strength.CONDITIONAL && !removing) != (rule.compensation() != null)) {
            throw ApiException.invalid("Preference value or conditional threshold is missing or unexpected");
        }
        return new Rule(field, strength, values, rule.compensation());
    }

    private static String normalizeValue(Field field, String value) {
        String code = value.strip().toUpperCase(Locale.ROOT);
        try {
            return switch (field) {
                case ROLE -> Role.valueOf(code).name();
                case EMPLOYMENT_TYPE -> Employment.valueOf(code).name();
                case EXPERIENCE_LEVEL -> Level.valueOf(code).name();
                case REMOTE_WORK -> WorkMode.valueOf(code).name();
                case COMPANY_TYPE -> CompanyType.valueOf(code).name();
                case LOCATION -> Text.location(value);
                case COMPANY, INDUSTRY, SKILL -> Text.key(value);
                case COMPENSATION -> throw ApiException.invalid("Compensation uses its typed amount field");
            };
        } catch (IllegalArgumentException invalid) {
            throw ApiException.invalid("Invalid categorical value for " + field);
        }
    }

    private record Key(Field field, Strength strength) { }
}
