package com.payroll.payroll.engine;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;

public final class StatutoryRules {
    private StatutoryRules() {}

    public static final BigDecimal ESI_WAGE_CEILING = BigDecimal.valueOf(21_000);
    public static final BigDecimal ESI_EMPLOYEE_RATE = new BigDecimal("0.0075");
    public static final BigDecimal ESI_EMPLOYER_RATE = new BigDecimal("0.0325");
    private static final YearMonth PF_CHANGE = YearMonth.of(2026, 9);
    private static final BigDecimal OLD_PF_CEILING = BigDecimal.valueOf(15_000);
    private static final BigDecimal NEW_PF_CEILING = BigDecimal.valueOf(25_000);

    public static BigDecimal providentFund(BigDecimal wages, BigDecimal rate, YearMonth period) {
        BigDecimal before = wages.min(OLD_PF_CEILING);
        BigDecimal after = wages.min(NEW_PF_CEILING);
        BigDecimal base;
        if (period.isBefore(PF_CHANGE)) {
            base = before;
        } else if (period.isAfter(PF_CHANGE)) {
            base = after;
        } else {
            base = before.multiply(BigDecimal.valueOf(16)).add(after.multiply(BigDecimal.valueOf(14)))
                    .divide(BigDecimal.valueOf(30), 6, RoundingMode.HALF_UP);
        }
        return base.multiply(rate).setScale(2, RoundingMode.HALF_UP);
    }

    public static BigDecimal professionalTax(String state, BigDecimal monthlyWages, int month) {
        String s = state == null ? "" : state.trim().toUpperCase();
        double w = monthlyWages.doubleValue();
        long pt;
        switch (s) {
            case "TS", "TG", "TELANGANA" -> pt = w <= 15_000 ? 0 : (w <= 20_000 ? 150 : 200);
            case "KA", "KARNATAKA" -> pt = w < 25_000 ? 0 : (month == 2 ? 300 : 200);
            case "MH", "MAHARASHTRA" -> pt = w <= 7_500 ? 0 : (w <= 10_000 ? 175 : (month == 2 ? 300 : 200));
            default -> pt = 200;
        }
        return BigDecimal.valueOf(pt).setScale(2, RoundingMode.UNNECESSARY);
    }

    public static BigDecimal gratuityAccrual(BigDecimal monthlyBasic) {
        return monthlyBasic.multiply(BigDecimal.valueOf(15)).divide(BigDecimal.valueOf(26 * 12), 2, RoundingMode.HALF_UP);
    }
}
