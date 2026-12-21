package com.payroll.payroll.engine;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

public record SalaryStructure(String name, BigDecimal basicPct, BigDecimal hraPctOfBasic, BigDecimal conveyanceMonthly,
                              boolean pfEnabled, BigDecimal pfRate) {

    public static final SalaryStructure DEFAULT = new SalaryStructure("DEFAULT", new BigDecimal("0.40"),
            new BigDecimal("0.50"), new BigDecimal("0.00"), true, new BigDecimal("0.12"));

    public static final SalaryStructure EXECUTIVE = new SalaryStructure("EXECUTIVE", new BigDecimal("0.50"),
            new BigDecimal("0.40"), new BigDecimal("1600.00"), true, new BigDecimal("0.12"));

    public static final SalaryStructure CONSULTANT = new SalaryStructure("CONSULTANT", new BigDecimal("0.50"),
            new BigDecimal("0.00"), new BigDecimal("0.00"), false, new BigDecimal("0.00"));

    private static final Map<String, SalaryStructure> REGISTRY = new LinkedHashMap<>();
    static {
        for (SalaryStructure s : new SalaryStructure[]{DEFAULT, EXECUTIVE, CONSULTANT}) {
            REGISTRY.put(s.name(), s);
        }
    }

    public static SalaryStructure byName(String name) {
        if (name == null) {
            return DEFAULT;
        }
        return REGISTRY.getOrDefault(name.trim().toUpperCase(), DEFAULT);
    }

    public static Map<String, SalaryStructure> all() {
        return Map.copyOf(REGISTRY);
    }
}
