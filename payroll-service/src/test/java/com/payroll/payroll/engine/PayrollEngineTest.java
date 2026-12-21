package com.payroll.payroll.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.Test;

class PayrollEngineTest {

    private static BigDecimal bd(String v) { return new BigDecimal(v); }

    @Test
    void firstMonthOfFinancialYearMatchesAnnualTaxOverTwelve() {
        var in = new PayrollEngine.Input(bd("2400000"), YearMonth.of(2026, 4));
        var o = PayrollEngine.compute(in);
        assertEquals(bd("24375.00"), o.incomeTax());
        assertEquals(bd("200000.00"), o.grossPay());
    }

    @Test
    void tdsSpreadsRemainingTaxOverRemainingMonths() {
        var in = new PayrollEngine.Input(bd("2400000"), YearMonth.of(2026, 12));
        in.ytdTaxable = bd("1600000");
        in.ytdTds = bd("195000");
        var o = PayrollEngine.compute(in);
        assertEquals(bd("24375.00"), o.incomeTax());
    }

    @Test
    void raiseMidYearRaisesTds() {
        var in = new PayrollEngine.Input(bd("3000000"), YearMonth.of(2026, 10));
        in.ytdTaxable = bd("1200000");
        in.ytdTds = bd("81250");
        var o = PayrollEngine.compute(in);
        assertTrue(o.incomeTax().compareTo(bd("30000")) > 0);
    }

    @Test
    void prorationScalesComponentsAndKeepsTheSumConsistent() {
        var in = new PayrollEngine.Input(bd("1200000"), YearMonth.of(2026, 6));
        in.paidDays = 15;
        var o = PayrollEngine.compute(in);
        assertEquals(bd("50000.00"), o.grossPay());
        assertEquals(o.grossPay(), o.basic().add(o.hra()).add(o.conveyance()).add(o.specialAllowance()));
        assertEquals(15, o.paidDays());
    }

    @Test
    void oldRegimeUsesDeclarationsAndCanBeatNewRegime() {
        var decl = new Declarations(bd("150000"), bd("25000"), bd("200000"), bd("50000"), bd("240000"), true);
        var oldIn = new PayrollEngine.Input(bd("1500000"), YearMonth.of(2026, 4));
        oldIn.regime = TaxRegime.OLD;
        oldIn.declarations = decl;
        var newIn = new PayrollEngine.Input(bd("1500000"), YearMonth.of(2026, 4));
        var o = PayrollEngine.compute(oldIn);
        var n = PayrollEngine.compute(newIn);
        assertTrue(o.projectedAnnualTax().compareTo(n.projectedAnnualTax()) < 0,
                "old " + o.projectedAnnualTax() + " new " + n.projectedAnnualTax());
    }

    @Test
    void newRegimeMarginalReliefCapsTaxJustAboveRebateLimit() {
        var r = TaxEngine.annualTax(TaxRegime.NEW, bd("1290000"), bd("500000"), bd("250000"), bd("2400"), Declarations.NONE);
        assertEquals(bd("15000.00"), r.taxBeforeCess());
    }

    @Test
    void professionalTaxFollowsState() {
        assertEquals(0, StatutoryRules.professionalTax("TS", bd("12000"), 5).signum());
        assertEquals(bd("150.00"), StatutoryRules.professionalTax("TS", bd("18000"), 5));
        assertEquals(bd("200.00"), StatutoryRules.professionalTax("KA", bd("50000"), 5));
        assertEquals(bd("300.00"), StatutoryRules.professionalTax("MH", bd("50000"), 2));
        assertEquals(bd("200.00"), StatutoryRules.professionalTax("", bd("50000"), 5));
    }

    @Test
    void lowWagesAttractEsiAndPfIsCapped() {
        var o = PayrollEngine.compute(new PayrollEngine.Input(bd("216000"), YearMonth.of(2026, 5)));
        assertEquals(bd("135.00"), o.esi());
        assertEquals(bd("585.00"), o.employerEsi());
        assertTrue(o.providentFund().compareTo(bd("1800")) <= 0);
    }

    @Test
    void oneOffItemsAreTaxedAndDeductionsReduceNet() {
        var in = new PayrollEngine.Input(bd("1200000"), YearMonth.of(2026, 4));
        in.bonus = bd("100000");
        in.loanEmi = bd("5000");
        in.reimbursements = bd("2000");
        var o = PayrollEngine.compute(in);
        assertEquals(bd("200000.00"), o.grossPay());
        assertEquals(bd("5000.00"), o.loanDeduction());
        assertEquals(o.grossPay().add(bd("2000")).subtract(o.totalDeductions()), o.netPay());
        assertTrue(o.incomeTax().signum() > 0);
    }

    @Test
    void finalMonthSettlesRemainingTax() {
        var in = new PayrollEngine.Input(bd("2400000"), YearMonth.of(2026, 9));
        in.ytdTaxable = bd("1000000");
        in.ytdTds = bd("100000");
        in.finalMonth = true;
        var o = PayrollEngine.compute(in);
        assertEquals(0, o.incomeTax().signum());
    }

    @Test
    void overtimeIsPaidAtDoubleRate() {
        var in = new PayrollEngine.Input(bd("1200000"), YearMonth.of(2026, 6));
        in.overtimeHours = bd("10");
        var o = PayrollEngine.compute(in);
        assertEquals(bd("3333.33"), o.overtimePay());
    }

    @Test
    void invalidCtcIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> PayrollEngine.compute(new PayrollEngine.Input(BigDecimal.ZERO, YearMonth.of(2026, 4))));
    }

    @Test
    void fiscalYearHelpers() {
        assertEquals(12, FiscalYear.monthsRemaining(YearMonth.of(2026, 4)));
        assertEquals(4, FiscalYear.monthsRemaining(YearMonth.of(2026, 12)));
        assertEquals(1, FiscalYear.monthsRemaining(YearMonth.of(2027, 3)));
        assertEquals("2026-27", FiscalYear.label(YearMonth.of(2027, 2)));
        assertEquals(YearMonth.of(2027, 3), FiscalYear.end(YearMonth.of(2026, 8)));
    }

    @Test
    void emiMatchesFormulaAndZeroRate() {
        assertEquals(bd("10000.00"), LoanCalculator.emi(bd("120000"), BigDecimal.ZERO, 12));
        assertEquals(bd("8884.88"), LoanCalculator.emi(bd("100000"), bd("12"), 12));
        assertEquals(bd("300.00"), LoanCalculator.nextDeduction(bd("300"), bd("1000")));
    }

    @Test
    void varianceFlagsBigChangesNewAndMissingEmployees() {
        var prev = List.of(new VarianceAnalyzer.Row("E1", "A", bd("100"), bd("1000"), bd("100")),
                new VarianceAnalyzer.Row("E2", "B", bd("100"), bd("1000"), bd("0")),
                new VarianceAnalyzer.Row("E3", "C", bd("100"), bd("1000"), bd("0")));
        var curr = List.of(new VarianceAnalyzer.Row("E1", "A", bd("100"), bd("1300"), bd("100")),
                new VarianceAnalyzer.Row("E2", "B", bd("100"), bd("1020"), bd("0")),
                new VarianceAnalyzer.Row("E4", "D", bd("100"), bd("900"), bd("0")));
        var flags = VarianceAnalyzer.analyse(curr, prev, bd("10"));
        assertTrue(flags.stream().anyMatch(f -> f.employeeCode().equals("E1") && f.reason().equals("NET_PAY_UP")));
        assertFalse(flags.stream().anyMatch(f -> f.employeeCode().equals("E2")));
        assertTrue(flags.stream().anyMatch(f -> f.employeeCode().equals("E4") && f.reason().equals("NEW_IN_PERIOD")));
        assertTrue(flags.stream().anyMatch(f -> f.employeeCode().equals("E3") && f.reason().equals("MISSING_IN_PERIOD")));
    }

    @Test
    void bankFileSkipsEmployeesWithoutBankDetails() {
        var f = BankFileGenerator.neft(List.of(
                new BankFileGenerator.Instruction("E1", "A, B", "123456789", "HDFC0001", bd("100.00"), "R1"),
                new BankFileGenerator.Instruction("E2", "C", null, null, bd("50.00"), "R2")), "999", "Salary 2026-12");
        assertEquals(1, f.count());
        assertEquals(List.of("E2"), f.missingBankDetails());
        assertTrue(f.csv().contains("\"A, B\""));
        assertEquals("*****6789", BankFileGenerator.mask("123456789"));
    }

    @Test
    void glJournalBalances() {
        var o = PayrollEngine.compute(new PayrollEngine.Input(bd("1800000"), YearMonth.of(2026, 7)));
        var row = new Reports.PayRow("E1", "A", "ENG", "CC1", o.basic(), o.grossPay(), o.providentFund(), o.esi(),
                o.professionalTax(), o.incomeTax(), o.loanDeduction(), o.recoveries(), o.reimbursements(), o.netPay(),
                o.employerPf(), o.employerEsi(), o.gratuityAccrual());
        String csv = Reports.glJournal(List.of(row), "2026-07");
        BigDecimal debit = BigDecimal.ZERO, credit = BigDecimal.ZERO;
        for (var line : Csv.parse(csv).subList(1, Csv.parse(csv).size())) {
            if (!line.get(3).isEmpty()) debit = debit.add(new BigDecimal(line.get(3)));
            if (!line.get(4).isEmpty()) credit = credit.add(new BigDecimal(line.get(4)));
        }
        assertEquals(0, debit.compareTo(credit), "debit " + debit + " credit " + credit);
    }

    @Test
    void csvRoundTripAndFormulaInjectionGuard() {
        var rows = Csv.parse("a,\"b,c\",\"d\"\"e\"\r\n1,2,3\n");
        assertEquals(List.of("a", "b,c", "d\"e"), rows.get(0));
        assertEquals(2, rows.size());
        assertEquals("'=SUM(A1)", Csv.escape("=SUM(A1)"));
        assertEquals("-5", Csv.escape("-5"));
    }

    @Test
    void pdfHasHeaderXrefAndTrailer() {
        var v = new PayslipPdf.View("Acme (Pvt) Ltd", "2026-12", "E1", "Asha Rao", "ENG", "Dev", 31, 31, 1, "APPROVED",
                List.of(new PayslipPdf.Line("Basic", bd("40000.00"))), List.of(new PayslipPdf.Line("PF", bd("1800.00"))),
                bd("98200.00"));
        String s = new String(PayslipPdf.render(v), StandardCharsets.ISO_8859_1);
        assertTrue(s.startsWith("%PDF-1.4"));
        assertTrue(s.trim().endsWith("%%EOF"));
        assertTrue(s.contains("Asha Rao"));
        assertTrue(s.contains("Acme \\(Pvt\\) Ltd"));
    }
}
