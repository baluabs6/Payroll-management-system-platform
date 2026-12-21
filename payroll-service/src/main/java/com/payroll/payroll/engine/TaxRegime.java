package com.payroll.payroll.engine;

public enum TaxRegime {
    OLD, NEW;

    public static TaxRegime parse(String s) {
        return "OLD".equalsIgnoreCase(s) ? OLD : NEW;
    }
}
