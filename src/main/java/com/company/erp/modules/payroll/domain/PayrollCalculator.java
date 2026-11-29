package com.company.erp.modules.payroll.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Pure, deterministic payroll arithmetic (BigDecimal only, HALF_UP at currency scale).
 *
 * <pre>
 * earnedBase  = baseSalary × paidDays / standardDays
 * gross       = earnedBase + allowance + nonTaxableAllowance + bonus
 * insurance   = min(insuranceSalary, cap) × employeeInsuranceRate
 * taxable     = max(0, gross − nonTaxableAllowance − insurance − personalDeduction − dependents × dependentDeduction)
 * incomeTax   = progressive(taxable, brackets)
 * net         = gross − insurance − incomeTax − otherDeduction
 * </pre>
 *
 * Rates, deductions and brackets come from the company's payroll policy (configurable, defaults documented
 * in docs/DATABASE.md); this class encodes no legal values itself.
 */
public final class PayrollCalculator {

    /** {@code upTo} is the upper bound of the bracket (inclusive) on monthly taxable income; null = unbounded. */
    public record Bracket(BigDecimal upTo, BigDecimal rate) {
    }

    public record Policy(BigDecimal employeeInsuranceRate, BigDecimal insuranceSalaryCap, BigDecimal personalDeduction,
            BigDecimal dependentDeduction, List<Bracket> brackets) {
    }

    public record Input(BigDecimal baseSalary, BigDecimal allowance, BigDecimal nonTaxableAllowance, BigDecimal insuranceSalary,
            int dependents, BigDecimal standardDays, BigDecimal paidDays, BigDecimal bonus, BigDecimal otherDeduction) {
    }

    public record Result(BigDecimal earnedBase, BigDecimal gross, BigDecimal insuranceBase, BigDecimal insurance,
            BigDecimal taxableIncome, BigDecimal incomeTax, BigDecimal net) {
    }

    private PayrollCalculator() {
    }

    public static Result calculate(Input in, Policy policy, int scale) {
        BigDecimal earned = in.standardDays().signum() <= 0 ? BigDecimal.ZERO
                : in.baseSalary().multiply(in.paidDays()).divide(in.standardDays(), scale, RoundingMode.HALF_UP);
        BigDecimal gross = earned.add(in.allowance()).add(in.nonTaxableAllowance()).add(in.bonus()).setScale(scale, RoundingMode.HALF_UP);

        BigDecimal insuranceBase = in.insuranceSalary() == null ? in.baseSalary() : in.insuranceSalary();
        if (policy.insuranceSalaryCap() != null && insuranceBase.compareTo(policy.insuranceSalaryCap()) > 0) {
            insuranceBase = policy.insuranceSalaryCap();
        }
        insuranceBase = insuranceBase.setScale(scale, RoundingMode.HALF_UP);
        BigDecimal insurance = insuranceBase.multiply(policy.employeeInsuranceRate()).setScale(scale, RoundingMode.HALF_UP);

        BigDecimal deductions = in.nonTaxableAllowance().add(insurance).add(policy.personalDeduction())
                .add(policy.dependentDeduction().multiply(BigDecimal.valueOf(in.dependents())));
        BigDecimal taxable = gross.subtract(deductions).max(BigDecimal.ZERO).setScale(scale, RoundingMode.HALF_UP);
        BigDecimal tax = progressiveTax(taxable, policy.brackets()).setScale(scale, RoundingMode.HALF_UP);
        BigDecimal net = gross.subtract(insurance).subtract(tax).subtract(in.otherDeduction()).setScale(scale, RoundingMode.HALF_UP);
        return new Result(earned, gross, insuranceBase, insurance, taxable, tax, net);
    }

    public static BigDecimal progressiveTax(BigDecimal taxable, List<Bracket> brackets) {
        BigDecimal tax = BigDecimal.ZERO;
        BigDecimal lower = BigDecimal.ZERO;
        for (Bracket b : brackets) {
            if (taxable.compareTo(lower) <= 0) break;
            BigDecimal upper = b.upTo() == null ? taxable : taxable.min(b.upTo());
            tax = tax.add(upper.subtract(lower).multiply(b.rate()));
            if (b.upTo() == null) break;
            lower = b.upTo();
        }
        return tax;
    }

    /** Validates bracket order: strictly increasing bounds, only the last unbounded, rates in [0,1). */
    public static void validate(List<Bracket> brackets) {
        if (brackets == null || brackets.isEmpty()) throw new IllegalArgumentException("At least one tax bracket is required");
        BigDecimal previous = BigDecimal.ZERO;
        for (int i = 0; i < brackets.size(); i++) {
            Bracket b = brackets.get(i);
            if (b.rate() == null || b.rate().signum() < 0 || b.rate().compareTo(BigDecimal.ONE) >= 0) {
                throw new IllegalArgumentException("Tax rates must be between 0 and 1");
            }
            boolean last = i == brackets.size() - 1;
            if (b.upTo() == null && !last) throw new IllegalArgumentException("Only the last bracket may be unbounded");
            if (b.upTo() != null) {
                if (b.upTo().compareTo(previous) <= 0) throw new IllegalArgumentException("Bracket bounds must increase");
                previous = b.upTo();
            }
        }
        if (brackets.get(brackets.size() - 1).upTo() != null) {
            throw new IllegalArgumentException("The last bracket must be unbounded");
        }
    }
}
