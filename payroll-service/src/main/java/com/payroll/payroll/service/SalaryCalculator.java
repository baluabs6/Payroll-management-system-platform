package com.payroll.payroll.service;

import com.payroll.payroll.engine.PayrollEngine;
import java.math.BigDecimal;
import java.time.YearMonth;
import org.springframework.stereotype.Component;

@Component
public class SalaryCalculator {

    public record Result(BigDecimal basic, BigDecimal hra, BigDecimal specialAllowance, BigDecimal gross,
                         BigDecimal providentFund, BigDecimal professionalTax, BigDecimal incomeTax,
                         BigDecimal totalDeductions, BigDecimal netPay) {}

    public Result calculate(BigDecimal annualCtc) {
        var o = PayrollEngine.compute(new PayrollEngine.Input(annualCtc, YearMonth.of(2026, 4)));
        return new Result(o.basic(), o.hra(), o.specialAllowance(), o.grossPay(), o.providentFund(),
                o.professionalTax(), o.incomeTax(), o.totalDeductions(), o.netPay());
    }
}
