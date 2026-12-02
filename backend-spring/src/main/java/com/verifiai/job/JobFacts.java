package com.verifiai.job;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

public final class JobFacts {
    private JobFacts() { }

    public enum Role { BACKEND, FORWARD_DEPLOYED, SOFTWARE, AI_ML, DATA, DEVOPS, FRONTEND, QA }
    public enum Employment { INTERNSHIP, FULL_TIME, CONTRACT, PART_TIME }
    public enum CompanyType { PRODUCT, FUNDED_STARTUP, SERVICE }
    public enum WorkMode { REMOTE, HYBRID, ONSITE }
    public enum Level { ENTRY_LEVEL, MID_LEVEL, SENIOR }
    public enum Currency { INR, USD, EUR, GBP, CAD, AUD, SGD, AED }
    public enum Period { MONTHLY, ANNUAL }
    public enum PayKind { STIPEND, BASE_SALARY, CTC }

    public record Money(@NotNull @DecimalMin("0") @Digits(integer = 10, fraction = 2) BigDecimal amount,
                        @NotNull Currency currency, @NotNull Period period, @NotNull PayKind kind) {
        public BigDecimal annualAmount() {
            return period == Period.MONTHLY ? amount.multiply(BigDecimal.valueOf(12)) : amount;
        }

        public Match meets(Money threshold) {
            if (!comparableTo(threshold)) return Match.UNKNOWN;
            return annualAmount().compareTo(threshold.annualAmount()) >= 0 ? Match.YES : Match.NO;
        }

        public boolean comparableTo(Money other) {
            return other != null && currency == other.currency && kind == other.kind;
        }
    }

    public enum Match { YES, NO, UNKNOWN }
}
