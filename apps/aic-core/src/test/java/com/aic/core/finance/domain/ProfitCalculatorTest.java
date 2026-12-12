package com.aic.core.finance.domain;

import static org.assertj.core.api.Assertions.assertThat;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class ProfitCalculatorTest {
    private final ProfitCalculator calculator = new ProfitCalculator();

    @Test
    void calculatesNetProfitWithoutFloatingPointRounding() {
        var result = calculator.calculate(new BigDecimal("125.50"), new BigDecimal("10.25"), new BigDecimal("2.50"));
        assertThat(result.netProfit()).isEqualByComparingTo("112.75");
    }

    @Test
    void calculatesHourlyProfitAndHandlesZeroDuration() {
        assertThat(calculator.hourlyProfit(new BigDecimal("30.00"), 2)).isEqualByComparingTo("15.00");
        assertThat(calculator.hourlyProfit(new BigDecimal("30.00"), 0)).isEqualByComparingTo("0.00");
    }

    @Test
    void rejectsNegativeAmounts() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
            calculator.calculate(new BigDecimal("10"), new BigDecimal("-1"), BigDecimal.ZERO)
        ).isInstanceOf(IllegalArgumentException.class);
    }
}
