package com.aic.core.finance.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

public final class ProfitCalculator {
    public record Result(BigDecimal revenue, BigDecimal operatingCosts, BigDecimal fees, BigDecimal netProfit) {}

    public Result calculate(BigDecimal revenue, BigDecimal operatingCosts, BigDecimal fees) {
        requireNonNegative(revenue, "revenue");
        requireNonNegative(operatingCosts, "operatingCosts");
        requireNonNegative(fees, "fees");
        BigDecimal normalizedRevenue = revenue.setScale(2, RoundingMode.HALF_UP);
        BigDecimal normalizedCosts = operatingCosts.setScale(2, RoundingMode.HALF_UP);
        BigDecimal normalizedFees = fees.setScale(2, RoundingMode.HALF_UP);
        return new Result(normalizedRevenue, normalizedCosts, normalizedFees,
            normalizedRevenue.subtract(normalizedCosts).subtract(normalizedFees).setScale(2, RoundingMode.HALF_UP));
    }

    public BigDecimal hourlyProfit(BigDecimal netProfit, long hours) {
        Objects.requireNonNull(netProfit, "netProfit");
        if (hours < 0) throw new IllegalArgumentException("hours cannot be negative");
        if (hours == 0) return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        return netProfit.divide(BigDecimal.valueOf(hours), 2, RoundingMode.HALF_UP);
    }

    private void requireNonNegative(BigDecimal amount, String field) {
        Objects.requireNonNull(amount, field);
        if (amount.signum() < 0) throw new IllegalArgumentException(field + " cannot be negative");
    }
}
