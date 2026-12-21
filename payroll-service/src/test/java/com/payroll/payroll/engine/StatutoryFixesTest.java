package com.payroll.payroll.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.time.YearMonth;
import org.junit.jupiter.api.Test;

class StatutoryFixesTest {
    private static BigDecimal bd(String v) { return new BigDecimal(v); }

    private static PayrollEngine.Input input(String ctc, int month) {
        return new PayrollEngine.Input(bd(ctc), YearMonth.of(2026, month));
    }

    @Test
    void pfCeilingFollowsTheWageMonth() {
        assertEquals(bd("1800.00"), PayrollEngine.compute(input("1200000", 8)).providentFund());
        assertEquals(bd("2360.00"), PayrollEngine.compute(input("1200000", 9)).providentFund());
        assertEquals(bd("3000.00"), PayrollEngine.compute(input("1200000", 10)).providentFund());
    }

    @Test
    void esiEligibilityIgnoresOvertimeAndKeepsExistingCover() {
        var in = input("240000", 11);
        in.overtimeHours = bd("40");
        assertEquals(1, PayrollEngine.compute(in).esi().signum());
        var above = input("300000", 11);
        assertEquals(0, PayrollEngine.compute(above).esi().signum());
        above.esiCovered = true;
        assertEquals(1, PayrollEngine.compute(above).esi().signum());
    }

    @Test
    void loanIsNotDeductedWhenThereIsNoPay() {
        var in = input("600000", 11);
        in.paidDays = 0;
        in.loanEmi = bd("5000");
        in.recoveries = bd("1000");
        var out = PayrollEngine.compute(in);
        assertEquals(bd("0.00"), out.loanDeduction());
        assertEquals(bd("0.00"), out.recoveries());
    }

    @Test
    void previousEmployerPayRaisesTax() {
        var plain = input("1500000", 11);
        var joined = input("1500000", 11);
        joined.declarations = new Declarations(null, null, null, null, null, false, bd("900000"), bd("0"));
        assertEquals(1, PayrollEngine.compute(joined).incomeTax().compareTo(PayrollEngine.compute(plain).incomeTax()));
    }
}
