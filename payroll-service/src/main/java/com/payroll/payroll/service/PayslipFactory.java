package com.payroll.payroll.service;

import com.payroll.payroll.client.EmployeeClient.EmployeeDto;
import com.payroll.payroll.domain.Payslip;
import com.payroll.payroll.domain.PayslipRepository;
import com.payroll.payroll.engine.Declarations;
import com.payroll.payroll.engine.FiscalYear;
import com.payroll.payroll.engine.LoanCalculator;
import com.payroll.payroll.engine.PayrollEngine;
import com.payroll.payroll.engine.SalaryStructure;
import com.payroll.payroll.engine.TaxRegime;
import com.payroll.payroll.ledger.Models.Adjustment;
import com.payroll.payroll.ledger.Models.Attendance;
import com.payroll.payroll.ledger.Models.Leave;
import com.payroll.payroll.ledger.Models.Loan;
import com.payroll.payroll.ledger.Repositories.AdjustmentRepository;
import com.payroll.payroll.ledger.Repositories.AttendanceRepository;
import com.payroll.payroll.ledger.Repositories.DeclarationRepository;
import com.payroll.payroll.support.PayrollProperties;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class PayslipFactory {

    private static final List<String> LIVE = List.of("DRAFT", "APPROVED");
    private static final BigDecimal ZERO = new BigDecimal("0.00");

    private final PayslipRepository payslips;
    private final AttendanceRepository attendance;
    private final AdjustmentRepository adjustments;
    private final DeclarationRepository declarations;
    private final PayrollProperties props;

    public PayslipFactory(PayslipRepository payslips, AttendanceRepository attendance, AdjustmentRepository adjustments,
                          DeclarationRepository declarations, PayrollProperties props) {
        this.payslips = payslips;
        this.attendance = attendance;
        this.adjustments = adjustments;
        this.declarations = declarations;
        this.props = props;
    }

    public record Opts(Integer lopOverride, LocalDate exitOverride, BigDecimal leaveEncashment,
                       BigDecimal noticeRecovery, BigDecimal gratuityPayout, Payslip previous, String payslipType) {
        public static Opts regular() { return new Opts(null, null, null, null, null, null, "REGULAR"); }
    }

    public record LoanRecovery(UUID loanId, BigDecimal amount) {}

    public static final class Computed {
        public Payslip slip;
        public String skipReason;
        public List<Adjustment> adjustments = List.of();
        public List<LoanRecovery> loanRecoveries = List.of();
        BigDecimal newLoanAmount = ZERO;
        BigDecimal loanRefund = ZERO;
        BigDecimal recoveryShortfall = ZERO;
    }

    public Computed compute(EmployeeDto emp, YearMonth period, Opts o) {
        Computed c = new Computed();
        BigDecimal ctc = emp.ctcFor(period);
        if (ctc == null || ctc.signum() <= 0) {
            c.skipReason = "NO_CTC";
            return c;
        }
        LocalDate start = period.atDay(1);
        LocalDate end = period.atEndOfMonth();
        LocalDate doj = emp.dateOfJoining();
        LocalDate exit = o.exitOverride() != null ? o.exitOverride() : emp.dateOfExit();
        if (doj != null && doj.isAfter(end)) {
            c.skipReason = "NOT_JOINED_YET";
            return c;
        }
        if (exit != null && exit.isBefore(start)) {
            c.skipReason = "ALREADY_EXITED";
            return c;
        }
        String code = emp.employeeCode();
        String p = period.toString();
        LocalDate from = doj != null && doj.isAfter(start) ? doj : start;
        LocalDate to = exit != null && exit.isBefore(end) ? exit : end;
        int activeDays = (int) ChronoUnit.DAYS.between(from, to) + 1;

        int lop;
        BigDecimal otHours = ZERO;
        if (o.lopOverride() != null) {
            lop = o.lopOverride();
        } else {
            lop = 0;
            if (props.getFeatures().isAttendance()) {
                Optional<Attendance> att = attendance.find(code, p);
                lop += att.map(Attendance::lopDays).orElse(0);
                otHours = att.map(Attendance::overtimeHours).orElse(ZERO);
            }
            if (props.getFeatures().isLeave()) {
                lop += unpaidLeaveDays(code, from, to);
            }
        }

        var in = new PayrollEngine.Input(ctc, period);
        in.structure = SalaryStructure.byName(emp.salaryStructure());
        in.regime = TaxRegime.parse(emp.taxRegime());
        in.state = emp.state() == null ? "" : emp.state();
        in.workingDays = period.lengthOfMonth();
        in.paidDays = Math.max(0, activeDays - lop);
        in.overtimeHours = otHours;
        in.finalMonth = exit != null && !exit.isAfter(end);
        if (props.getFeatures().isTaxDeclarations()) {
            in.declarations = declarations.find(code, FiscalYear.label(period))
                    .map(d -> new Declarations(d.section80c(), d.section80d(), d.homeLoanInterest(), d.nps80ccd1b(),
                            d.annualRentPaid(), d.metroCity(), d.previousEmployerIncome(), d.previousEmployerTds()))
                    .orElse(Declarations.NONE);
        }
        BigDecimal ytdTaxable = ZERO, ytdTds = ZERO;
        for (Payslip prior : payslips.findByEmployeeCodeAndPayPeriodGreaterThanEqualAndPayPeriodLessThanAndStatusIn(
                code, FiscalYear.start(period).toString(), p, LIVE)) {
            ytdTaxable = ytdTaxable.add(nz(prior.grossPay));
            ytdTds = ytdTds.add(nz(prior.incomeTax));
        }

        String esiStart = YearMonth.of(FiscalYear.startYear(period),
                period.getMonthValue() >= 4 && period.getMonthValue() <= 9 ? 4 : 10).toString();
        in.esiCovered = payslips.findByEmployeeCodeAndPayPeriodGreaterThanEqualAndPayPeriodLessThanAndStatusIn(
                code, esiStart, p, LIVE).stream().anyMatch(s -> nz(s.esi).signum() > 0);
        in.ytdTaxable = ytdTaxable;
        in.ytdTds = ytdTds;

        if (o.previous() != null) {
            Payslip prev = o.previous();
            in.bonus = nz(prev.bonus);
            in.arrears = nz(prev.arrears);
            in.reimbursements = nz(prev.reimbursements);
            in.recoveries = nz(prev.recoveries);
            in.loanEmi = nz(prev.loanDeduction);
            in.leaveEncashment = nz(prev.leaveEncashment);
            in.noticeRecovery = nz(prev.noticeRecovery);
            in.gratuityPayout = nz(prev.gratuityPayout);
            if (in.finalMonth && props.getFeatures().isLoans()) {
                c.loanRecoveries = adjustments.activeLoans(code).stream()
                        .map(l -> new LoanRecovery(l.id(), l.outstanding())).toList();
                for (LoanRecovery r : c.loanRecoveries) in.loanEmi = in.loanEmi.add(r.amount());
            }
        } else {
            List<Adjustment> due = props.getFeatures().isAdjustments() ? adjustments.dueAdjustments(code, p) : List.of();
            for (Adjustment a : due) {
                switch (a.kind()) {
                    case "BONUS" -> in.bonus = in.bonus.add(a.amount());
                    case "ARREARS" -> in.arrears = in.arrears.add(a.amount());
                    case "REIMBURSEMENT" -> in.reimbursements = in.reimbursements.add(a.amount());
                    case "RECOVERY" -> in.recoveries = in.recoveries.add(a.amount());
                    default -> { }
                }
            }
            c.adjustments = due;
            List<LoanRecovery> recoveries = new ArrayList<>();
            if (props.getFeatures().isLoans()) {
                for (Loan l : adjustments.activeLoans(code)) {

                    BigDecimal amt = in.finalMonth ? l.outstanding() : LoanCalculator.nextDeduction(l.outstanding(), l.emi());
                    if (amt.signum() > 0) {
                        recoveries.add(new LoanRecovery(l.id(), amt));
                        in.loanEmi = in.loanEmi.add(amt);
                    }
                }
            }
            c.loanRecoveries = recoveries;
        }
        if (o.leaveEncashment() != null) in.leaveEncashment = in.leaveEncashment.add(o.leaveEncashment());
        if (o.noticeRecovery() != null) in.noticeRecovery = in.noticeRecovery.add(o.noticeRecovery());
        if (o.gratuityPayout() != null) in.gratuityPayout = in.gratuityPayout.add(o.gratuityPayout());

        PayrollEngine.Output out = PayrollEngine.compute(in);
        c.slip = toPayslip(emp, p, in, out, o);
        BigDecimal recorded = o.previous() == null ? ZERO : nz(o.previous().loanDeduction);
        c.newLoanAmount = out.loanDeduction().subtract(recorded).max(ZERO);
        c.loanRefund = recorded.subtract(out.loanDeduction()).max(ZERO);
        c.recoveryShortfall = nz(in.recoveries).subtract(out.recoveries()).max(ZERO);
        return c;
    }

    public void applyLedger(Computed c, String period) {
        String code = c.slip.employeeCode;
        for (Adjustment a : c.adjustments) {
            adjustments.markApplied(a.id(), period);
            adjustments.recordUse(code, period, "ADJUSTMENT", a.id(), a.amount());
        }
        BigDecimal left = c.newLoanAmount;
        for (LoanRecovery r : c.loanRecoveries) {
            BigDecimal amount = r.amount().min(left);
            if (amount.signum() > 0) {
                adjustments.reduceLoan(r.loanId(), amount);
                adjustments.recordUse(code, period, "LOAN", r.loanId(), amount);
                left = left.subtract(amount);
            }
        }
        if (c.loanRefund.signum() > 0) {
            adjustments.refundLoans(code, period, c.loanRefund);
        }
        if (c.recoveryShortfall.signum() > 0) {
            adjustments.carryForward(code, period, c.recoveryShortfall);
        }
    }

    public void releaseLedger(String code, String period) {
        adjustments.release(code, period);
    }

    private int unpaidLeaveDays(String code, LocalDate from, LocalDate to) {
        int days = 0;
        for (Leave l : attendance.approvedUnpaid(code, from, to)) {
            LocalDate a = l.fromDate().isAfter(from) ? l.fromDate() : from;
            LocalDate b = l.toDate().isBefore(to) ? l.toDate() : to;
            if (!b.isBefore(a)) {
                days += (int) ChronoUnit.DAYS.between(a, b) + 1;
            }
        }
        return days;
    }

    private Payslip toPayslip(EmployeeDto emp, String period, PayrollEngine.Input in, PayrollEngine.Output r, Opts o) {
        Payslip s = new Payslip();
        s.employeeCode = emp.employeeCode();
        s.employeeName = emp.fullName();
        s.email = emp.email();
        s.payPeriod = period;
        s.payslipType = o.payslipType();
        s.department = emp.department();
        s.costCentre = emp.costCentre();
        s.state = emp.state();
        s.taxRegime = r.regime().name();
        s.salaryStructure = in.structure.name();
        s.workingDays = r.workingDays();
        s.paidDays = r.paidDays();
        s.basic = r.basic();
        s.hra = r.hra();
        s.conveyance = r.conveyance();
        s.specialAllowance = r.specialAllowance();
        s.overtimePay = r.overtimePay();
        s.bonus = r.bonus();
        s.arrears = r.arrears();
        s.leaveEncashment = r.leaveEncashment();
        s.grossPay = r.grossPay();
        s.reimbursements = r.reimbursements();
        s.gratuityPayout = r.gratuityPayout();
        s.providentFund = r.providentFund();
        s.esi = r.esi();
        s.professionalTax = r.professionalTax();
        s.incomeTax = r.incomeTax();
        s.loanDeduction = r.loanDeduction();
        s.recoveries = r.recoveries();
        s.noticeRecovery = r.noticeRecovery();
        s.totalDeductions = r.totalDeductions();
        s.netPay = r.netPay();
        s.employerPf = r.employerPf();
        s.employerEsi = r.employerEsi();
        s.gratuityAccrual = r.gratuityAccrual();
        s.projectedAnnualTax = r.projectedAnnualTax();
        s.generatedAt = Instant.now();
        return s;
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? ZERO : v;
    }
}
