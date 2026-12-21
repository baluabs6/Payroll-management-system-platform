package com.payroll.payroll.engine;

import java.time.YearMonth;

public final class FiscalYear {
    private FiscalYear() {}

    public static int startYear(YearMonth p) {
        return p.getMonthValue() >= 4 ? p.getYear() : p.getYear() - 1;
    }

    public static String label(YearMonth p) {
        int y = startYear(p);
        return y + "-" + String.format("%02d", (y + 1) % 100);
    }

    public static YearMonth start(YearMonth p) {
        return YearMonth.of(startYear(p), 4);
    }

    public static YearMonth end(YearMonth p) {
        return YearMonth.of(startYear(p) + 1, 3);
    }

    public static int monthsRemaining(YearMonth p) {
        int m = p.getMonthValue();
        return m >= 4 ? 12 - (m - 4) : 3 - m + 1;
    }

    public static YearMonth parseStart(String label) {
        if (label == null || !label.matches("\\d{4}-\\d{2}")) {
            throw new IllegalArgumentException("financial year must look like 2026-27");
        }
        return YearMonth.of(Integer.parseInt(label.substring(0, 4)), 4);
    }
}
