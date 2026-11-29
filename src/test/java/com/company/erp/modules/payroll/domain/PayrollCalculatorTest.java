package com.company.erp.modules.payroll.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;

class PayrollCalculatorTest {

    private static final List<PayrollCalculator.Bracket> VN = List.of(
            b("5000000", "0.05"), b("10000000", "0.10"), b("18000000", "0.15"), b("32000000", "0.20"),
            b("52000000", "0.25"), b("80000000", "0.30"), new PayrollCalculator.Bracket(null, new BigDecimal("0.35")));

    private static final PayrollCalculator.Policy POLICY = new PayrollCalculator.Policy(new BigDecimal("0.105"), null,
            new BigDecimal("15500000"), new BigDecimal("6200000"), VN);

    private static PayrollCalculator.Bracket b(String upTo, String rate) {
        return new PayrollCalculator.Bracket(new BigDecimal(upTo), new BigDecimal(rate));
    }

    private static PayrollCalculator.Input input(String base, String nonTaxable, int dependents, String paidDays) {
        return new PayrollCalculator.Input(new BigDecimal(base), BigDecimal.ZERO, new BigDecimal(nonTaxable), null, dependents,
                new BigDecimal("22"), new BigDecimal(paidDays), BigDecimal.ZERO, BigDecimal.ZERO);
    }

    @Test
    void progressiveTaxAcrossBrackets() {
        assertThat(PayrollCalculator.progressiveTax(new BigDecimal("0"), VN)).isEqualByComparingTo("0");
        assertThat(PayrollCalculator.progressiveTax(new BigDecimal("5000000"), VN)).isEqualByComparingTo("250000");
        // 250k + 500k + 1.2M + 2.8M + 5M + 8.4M + 7M (20M at 35%)
        assertThat(PayrollCalculator.progressiveTax(new BigDecimal("100000000"), VN)).isEqualByComparingTo("25150000");
    }

    @Test
    void fullMonthWithDependentAndNonTaxableAllowance() {
        var r = PayrollCalculator.calculate(input("30000000", "730000", 1, "22"), POLICY, 0);
        // gross 30.73M; insurance 3.15M; taxable 30.73 - 0.73 - 3.15 - 15.5 - 6.2 = 5.15M -> tax 250k + 15k
        assertThat(r.gross()).isEqualByComparingTo("30730000");
        assertThat(r.insurance()).isEqualByComparingTo("3150000");
        assertThat(r.taxableIncome()).isEqualByComparingTo("5150000");
        assertThat(r.incomeTax()).isEqualByComparingTo("265000");
        assertThat(r.net()).isEqualByComparingTo("27315000");
        assertThat(r.net().scale()).isZero();
    }

    @Test
    void prorationRoundsHalfUpAtCurrencyScaleAndTaxableNeverNegative() {
        var r = PayrollCalculator.calculate(input("10000000", "0", 0, "7"), POLICY, 0);
        // 10M * 7 / 22 = 3,181,818.18 -> 3,181,818
        assertThat(r.earnedBase()).isEqualByComparingTo("3181818");
        assertThat(r.taxableIncome()).isEqualByComparingTo("0");
        assertThat(r.incomeTax()).isEqualByComparingTo("0");
    }

    @Test
    void insuranceCapApplies() {
        var capped = new PayrollCalculator.Policy(new BigDecimal("0.105"), new BigDecimal("46800000"),
                new BigDecimal("15500000"), new BigDecimal("6200000"), VN);
        var r = PayrollCalculator.calculate(input("100000000", "0", 0, "22"), capped, 0);
        assertThat(r.insuranceBase()).isEqualByComparingTo("46800000");
        assertThat(r.insurance()).isEqualByComparingTo("4914000");
    }

    @Test
    void bracketsAreValidated() {
        assertThatThrownBy(() -> PayrollCalculator.validate(List.of(b("10", "0.1"), b("5", "0.2"),
                new PayrollCalculator.Bracket(null, new BigDecimal("0.3"))))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PayrollCalculator.validate(List.of(b("10", "0.1")))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PayrollCalculator.validate(List.of(new PayrollCalculator.Bracket(null, new BigDecimal("1.2")))))
                .isInstanceOf(IllegalArgumentException.class);
        PayrollCalculator.validate(VN);
    }
}
