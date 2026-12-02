package com.verifiai.preference;

import com.verifiai.common.ApiException;
import org.junit.jupiter.api.Test;
import java.util.List;

import static com.verifiai.preference.Preferences.*;
import static org.assertj.core.api.Assertions.*;

class PreferencesTest {
    @Test void replaceAndRemovalPreserveUnrelatedPreferences() {
        var role = new Rule(Field.ROLE, Strength.PREFERRED, List.of("BACKEND"), null);
        var location = new Rule(Field.LOCATION, Strength.REQUIRED, List.of("bengaluru"), null);
        var added = apply(List.of(role, location), List.of(op(Kind.ADD, Field.ROLE, Strength.PREFERRED, "FORWARD_DEPLOYED")));
        assertThat(added.getFirst().values()).containsExactly("BACKEND", "FORWARD_DEPLOYED");
        var updated = apply(added, List.of(op(Kind.UPDATE, Field.LOCATION, Strength.REQUIRED, "Gurgaon")));
        assertThat(updated.getLast().values()).containsExactly("gurugram");
        assertThat(apply(updated, List.of(op(Kind.REMOVE, Field.LOCATION, Strength.REQUIRED)))).containsExactly(added.getFirst());
    }

    @Test void contradictionsAndUntypedConditionsAreRejected() {
        assertThatThrownBy(() -> apply(List.of(), List.of(op(Kind.ADD, Field.ROLE, Strength.REQUIRED, "BACKEND"),
                op(Kind.ADD, Field.ROLE, Strength.EXCLUDED, "BACKEND")))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> apply(List.of(), List.of(op(Kind.ADD, Field.COMPANY_TYPE, Strength.CONDITIONAL, "SERVICE"))))
                .isInstanceOf(ApiException.class);
    }

    @Test void disjunctionRetainsOtherRequiredAlternatives() {
        var result = apply(List.of(), List.of(op(Kind.ADD, Field.ROLE, Strength.REQUIRED, "BACKEND", "FORWARD_DEPLOYED"),
                op(Kind.ADD, Field.ROLE, Strength.EXCLUDED, "BACKEND")));
        assertThat(result).hasSize(2);
    }

    private Operation op(Kind kind, Field field, Strength strength, String... values) {
        return new Operation(kind, new Rule(field, strength, List.of(values), null), "explicit request");
    }
}
