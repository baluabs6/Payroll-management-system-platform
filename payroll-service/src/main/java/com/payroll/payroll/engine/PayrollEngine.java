package com.payroll.payroll.engine;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;

public final class PayrollEngine {
    private PayrollEngine() {}

    private static final BigDecimal TWELVE = BigDecimal.valueOf(12);
    private static final BigDecimal ZERO = new BigDecimal("0.00");

    public static final class Input {
        public BigDecimal annualCtc;
        public YearMonth period;
        public SalaryStructure structure = SalaryStructure.DEFAULT;
        public TaxRegime regime = TaxRegime.NEW;
        public String state = "";
        public Declarations declarations = Declarations.NONE;
        public int workingDays;
        public int paidDays;
        public BigDecimal overtimeHours = ZERO;
        public BigDecimal bonus = ZERO;
        public BigDecimal arrears = ZERO;
        public BigDecimal leaveEncashment = ZERO;
        public BigDecimal reimbursements = ZERO;
        public BigDecimal gratuityPayout = ZERO;
        public BigDecimal recoveries = ZERO;
        public BigDecimal noticeRecovery = ZERO;
        public BigDecimal loanEmi = ZERO;
        public BigDecimal ytdTaxable = ZERO;
        public BigDecimal ytdTds = ZERO;
        public boolean esiCovered;
        public boolean finalMonth;

        public Input(BigDecimal annualCtc, YearMonth period) {
            this.annualCtc = annualCtc;
            this.period = period;
            this.workingDays = period.lengthOfMonth();
            this.paidDays = this.workingDays;
        }
    }

    public record Output(BigDecimal basic, BigDecimal hra, BigDecimal conveyance, BigDecimal specialAllowance,
                         BigDecimal overtimePay, BigDecimal bonus, BigDecimal arrears, BigDecimal leaveEncashment,
                         BigDecimal grossPay, BigDecimal reimbursements, BigDecimal gratuityPayout,
                         BigDecimal providentFund, BigDecimal esi, BigDecimal professionalTax, BigDecimal incomeTax,
                         BigDecimal loanDeduction, BigDecimal recoveries, BigDecimal noticeRecovery,
                         BigDecimal totalDeductions, BigDecimal netPay,
                         BigDecimal employerPf, BigDecimal employerEsi, BigDecimal gratuityAccrual,
                         int workingDays, int paidDays,
                         BigDecimal projectedAnnualTax, BigDecimal projectedTaxableIncome,
                         BigDecimal ytdTaxableAfter, BigDecimal ytdTdsAfter, TaxRegime regime) {}

    public static Output compute(Input in) {
        if (in.annualCtc == null || in.annualCtc.signum() <= 0) {
            throw new IllegalArgumentException("annualCtc must be positive");
        }
        int wd = Math.max(1, in.workingDays);
        int pd = Math.max(0, Math.min(in.paidDays, wd));
        boolean full = pd == wd;
        BigDecimal ratio = BigDecimal.valueOf(pd).divide(BigDecimal.valueOf(wd), 8, RoundingMode.HALF_UP);
        SalaryStructure s = in.structure == null ? SalaryStructure.DEFAULT : in.structure;

        BigDecimal fullGross = r2(in.annualCtc.divide(TWELVE, 4, RoundingMode.HALF_UP));
        BigDecimal fullBasic = r2(fullGross.multiply(s.basicPct()));
        BigDecimal fullHra = r2(fullBasic.multiply(s.hraPctOfBasic()));
        BigDecimal fullConv = r2(s.conveyanceMonthly().min(fullGross.subtract(fullBasic).subtract(fullHra)).max(BigDecimal.ZERO));

        BigDecimal grossPaid = full ? fullGross : r2(fullGross.multiply(ratio));
        BigDecimal basic = full ? fullBasic : r2(fullBasic.multiply(ratio));
        BigDecimal hra = full ? fullHra : r2(fullHra.multiply(ratio));
        BigDecimal conv = full ? fullConv : r2(fullConv.multiply(ratio));
        BigDecimal special = grossPaid.subtract(basic).subtract(hra).subtract(conv);

        BigDecimal ot = ZERO;
        if (in.overtimeHours != null && in.overtimeHours.signum() > 0) {
            BigDecimal hourly = fullBasic.divide(BigDecimal.valueOf(wd * 8L), 6, RoundingMode.HALF_UP);
            ot = r2(in.overtimeHours.multiply(hourly).multiply(BigDecimal.valueOf(2)));
        }
        BigDecimal bonus = nz(in.bonus), arrears = nz(in.arrears), leaveEnc = nz(in.leaveEncashment);
        BigDecimal taxableThisMonth = grossPaid.add(ot).add(bonus).add(arrears).add(leaveEnc);

        BigDecimal pf = ZERO;
        if (s.pfEnabled()) {
            pf = StatutoryRules.providentFund(basic.add(special), s.pfRate(), in.period);
        }
        BigDecimal wages = grossPaid.add(ot);
        BigDecimal esi = ZERO, employerEsi = ZERO;

        if (wages.signum() > 0 && (in.esiCovered || fullGross.compareTo(StatutoryRules.ESI_WAGE_CEILING) <= 0)) {
            esi = r2(wages.multiply(StatutoryRules.ESI_EMPLOYEE_RATE));
            employerEsi = r2(wages.multiply(StatutoryRules.ESI_EMPLOYER_RATE));
        }
        BigDecimal pt = StatutoryRules.professionalTax(in.state, wages, in.period.getMonthValue()).setScale(2, RoundingMode.HALF_UP);

        int remaining = in.finalMonth ? 1 : FiscalYear.monthsRemaining(in.period);
        Declarations d = in.declarations == null ? Declarations.NONE : in.declarations;
        BigDecimal ytdTaxable = nz(in.ytdTaxable).add(nz(d.previousEmployerIncome()));
        BigDecimal ytdTds = nz(in.ytdTds).add(nz(d.previousEmployerTds()));
        BigDecimal projected = ytdTaxable.add(taxableThisMonth);
        if (!in.finalMonth) {
            projected = projected.add(fullGross.multiply(BigDecimal.valueOf(remaining - 1L)));
        }
        TaxEngine.TaxResult tax = TaxEngine.annualTax(in.regime == null ? TaxRegime.NEW : in.regime, projected,
                fullBasic.multiply(TWELVE), fullHra.multiply(TWELVE), pt.multiply(TWELVE), in.declarations);
        BigDecimal tds = r2(tax.totalTax().subtract(ytdTds).divide(BigDecimal.valueOf(remaining), 4, RoundingMode.HALF_UP)).max(ZERO);

        BigDecimal reimb = nz(in.reimbursements), grat = nz(in.gratuityPayout);
        BigDecimal loan = nz(in.loanEmi), rec = nz(in.recoveries), notice = nz(in.noticeRecovery);

        BigDecimal available = taxableThisMonth.add(reimb).add(grat)
                .subtract(pf.add(esi).add(pt).add(tds).add(notice)).max(ZERO);
        rec = rec.min(available);
        loan = loan.min(available.subtract(rec));
        BigDecimal deductions = pf.add(esi).add(pt).add(tds).add(loan).add(rec).add(notice);
        BigDecimal gross = taxableThisMonth;
        BigDecimal net = gross.add(reimb).add(grat).subtract(deductions).max(ZERO);

        return new Output(basic, hra, conv, special, ot, bonus, arrears, leaveEnc, gross, reimb, grat,
                pf, esi, pt, tds, loan, rec, notice, deductions, net,
                pf, employerEsi, StatutoryRules.gratuityAccrual(basic.add(special)), wd, pd,
                tax.totalTax(), tax.taxableIncome(), r2(ytdTaxable.add(taxableThisMonth)), r2(ytdTds.add(tds)),
                in.regime == null ? TaxRegime.NEW : in.regime);
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? ZERO : r2(v);
    }

    static BigDecimal r2(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }
}
