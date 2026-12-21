package com.payroll.payroll.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class SalaryCalculatorTest {

    private final SalaryCalculator calculator = new SalaryCalculator();

    @Test
    void ctcUnderRebateLimitPaysNoIncomeTax() {
        var r = calculator.calculate(new BigDecimal("1200000"));
        assertEquals(new BigDecimal("100000.00"), r.gross());
        assertEquals(new BigDecimal("40000.00"), r.basic());
        assertEquals(new BigDecimal("20000.00"), r.hra());
        assertEquals(new BigDecimal("40000.00"), r.specialAllowance());
        assertEquals(new BigDecimal("1800.00"), r.providentFund());
        assertEquals(new BigDecimal("200.00"), r.professionalTax());
        assertEquals(0, r.incomeTax().signum());
        assertEquals(new BigDecimal("98000.00"), r.netPay());
    }

    @Test
    void highCtcPaysSlabTaxWithCess() {
        var r = calculator.calculate(new BigDecimal("2400000"));
        assertEquals(new BigDecimal("24375.00"), r.incomeTax());
        assertEquals(new BigDecimal("200000.00"), r.gross());
        assertEquals(new BigDecimal("173625.00"), r.netPay());
    }

    @Test
    void componentsAddUp() {
        var r = calculator.calculate(new BigDecimal("1875000"));
        assertEquals(r.gross(), r.basic().add(r.hra()).add(r.specialAllowance()));
        assertEquals(r.gross().subtract(r.totalDeductions()), r.netPay());
        assertTrue(r.netPay().signum() > 0);
    }
}
