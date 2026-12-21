package com.payroll.payroll.engine;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

public final class LoanCalculator {
    private LoanCalculator() {}

    public static BigDecimal emi(BigDecimal principal, BigDecimal annualRatePct, int months) {
        if (principal == null || principal.signum() <= 0 || months <= 0) {
            throw new IllegalArgumentException("principal and tenure must be positive");
        }
        if (annualRatePct == null || annualRatePct.signum() == 0) {
            return principal.divide(BigDecimal.valueOf(months), 2, RoundingMode.HALF_UP);
        }
        BigDecimal r = annualRatePct.divide(BigDecimal.valueOf(1200), MathContext.DECIMAL64);
        BigDecimal pow = BigDecimal.ONE.add(r).pow(months, MathContext.DECIMAL64);
        return principal.multiply(r).multiply(pow).divide(pow.subtract(BigDecimal.ONE), 2, RoundingMode.HALF_UP);
    }

    public static BigDecimal nextDeduction(BigDecimal outstanding, BigDecimal emi) {
        return outstanding.min(emi).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
    }
}
