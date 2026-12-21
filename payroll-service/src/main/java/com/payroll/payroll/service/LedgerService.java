package com.payroll.payroll.service;

import com.payroll.payroll.engine.Csv;
import com.payroll.payroll.engine.LoanCalculator;
import com.payroll.payroll.ledger.Models.Adjustment;
import com.payroll.payroll.ledger.Models.Attendance;
import com.payroll.payroll.ledger.Models.Leave;
import com.payroll.payroll.ledger.Models.Loan;
import com.payroll.payroll.ledger.Repositories.AdjustmentRepository;
import com.payroll.payroll.ledger.Repositories.AttendanceRepository;
import com.payroll.payroll.support.AuditService;
import com.payroll.payroll.support.Exceptions;
import com.payroll.payroll.support.PayrollProperties;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class LedgerService {

    private static final Set<String> KINDS = Set.of("REIMBURSEMENT", "BONUS", "ARREARS", "RECOVERY");
    private static final Set<String> LEAVE_TYPES = Set.of("PAID", "UNPAID", "SICK");

    private final AdjustmentRepository adjustments;
    private final AttendanceRepository attendance;
    private final PayrollProperties props;
    private final AuditService audit;

    public LedgerService(AdjustmentRepository adjustments, AttendanceRepository attendance, PayrollProperties props, AuditService audit) {
        this.adjustments = adjustments;
        this.attendance = attendance;
        this.props = props;
        this.audit = audit;
    }

    public Adjustment requestAdjustment(String code, String kind, BigDecimal amount, String description,
                                        String payPeriod, String actor, boolean admin) {
        props.requireFeature("adjustments");
        String k = kind == null ? "" : kind.toUpperCase();
        if (!KINDS.contains(k)) {
            throw new IllegalArgumentException("kind must be one of " + KINDS);
        }
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
        if (!admin && !k.equals("REIMBURSEMENT")) {
            throw new IllegalArgumentException("employees may only request reimbursements");
        }
        if (payPeriod != null && !payPeriod.isBlank()) {
            YearMonth.parse(payPeriod);
        }
        UUID id = adjustments.insertAdjustment(code, k, amount, description, blankToNull(payPeriod), actor);
        audit.record(actor, "ADJUSTMENT_REQUESTED", "EMPLOYEE", code, k + " " + amount);
        return adjustments.findAdjustment(id).orElseThrow();
    }

    public List<Adjustment> listAdjustments(String code, String status) {
        props.requireFeature("adjustments");
        return adjustments.listAdjustments(blankToNull(code), blankToNull(status));
    }

    public Adjustment decideAdjustment(UUID id, boolean approve, String actor) {
        props.requireFeature("adjustments");
        Adjustment a = adjustments.findAdjustment(id).orElseThrow(() -> new Exceptions.NotFound("adjustment not found"));
        requirePending(a.status(), a.requestedBy(), actor);
        adjustments.decideAdjustment(id, approve ? "APPROVED" : "REJECTED", actor);
        audit.record(actor, approve ? "ADJUSTMENT_APPROVED" : "ADJUSTMENT_REJECTED", "EMPLOYEE", a.employeeCode(), a.kind() + " " + a.amount());
        return adjustments.findAdjustment(id).orElseThrow();
    }

    public Loan requestLoan(String code, String kind, BigDecimal principal, BigDecimal ratePct, int tenureMonths, String actor) {
        props.requireFeature("loans");
        String k = "ADVANCE".equalsIgnoreCase(kind) ? "ADVANCE" : "LOAN";
        if (tenureMonths < 1 || tenureMonths > 60) {
            throw new IllegalArgumentException("tenureMonths must be between 1 and 60");
        }
        BigDecimal rate = "ADVANCE".equals(k) || ratePct == null ? BigDecimal.ZERO : ratePct;
        if (rate.signum() < 0 || rate.compareTo(BigDecimal.valueOf(36)) > 0) {
            throw new IllegalArgumentException("annualRatePct must be between 0 and 36");
        }
        BigDecimal emi = LoanCalculator.emi(principal, rate, tenureMonths);
        BigDecimal totalRepayable = emi.multiply(BigDecimal.valueOf(tenureMonths));
        UUID id = adjustments.insertLoan(code, k, principal, rate, tenureMonths, emi, totalRepayable, actor);
        audit.record(actor, "LOAN_REQUESTED", "EMPLOYEE", code, k + " " + principal + " over " + tenureMonths + " months");
        return adjustments.findLoan(id).orElseThrow();
    }

    public List<Loan> listLoans(String code, String status) {
        props.requireFeature("loans");
        return adjustments.listLoans(blankToNull(code), blankToNull(status));
    }

    public Loan decideLoan(UUID id, boolean approve, String actor) {
        props.requireFeature("loans");
        Loan l = adjustments.findLoan(id).orElseThrow(() -> new Exceptions.NotFound("loan not found"));
        requirePending(l.status(), l.requestedBy(), actor);
        adjustments.decideLoan(id, approve ? "ACTIVE" : "REJECTED", actor);
        audit.record(actor, approve ? "LOAN_APPROVED" : "LOAN_REJECTED", "EMPLOYEE", l.employeeCode(), l.kind() + " " + l.principal());
        return adjustments.findLoan(id).orElseThrow();
    }

    public record AttendanceEntry(String employeeCode, Integer lopDays, BigDecimal overtimeHours) {}

    public int saveAttendance(String period, List<AttendanceEntry> entries, String actor) {
        props.requireFeature("attendance");
        YearMonth.parse(period);
        for (AttendanceEntry e : entries) {
            int lop = e.lopDays() == null ? 0 : e.lopDays();
            BigDecimal ot = e.overtimeHours() == null ? BigDecimal.ZERO : e.overtimeHours();
            if (lop < 0 || lop > 31 || ot.signum() < 0) {
                throw new IllegalArgumentException("invalid attendance for " + e.employeeCode());
            }
            attendance.upsert(e.employeeCode(), period, lop, ot);
        }
        audit.record(actor, "ATTENDANCE_SAVED", "PERIOD", period, entries.size() + " rows");
        return entries.size();
    }

    public int importAttendance(String period, String csv, String actor) {
        List<AttendanceEntry> entries = new ArrayList<>();
        var rows = Csv.parse(csv);
        for (int i = 1; i < rows.size(); i++) {
            var r = rows.get(i);
            if (r.size() < 2 || r.get(0).isBlank()) {
                throw new IllegalArgumentException("row " + (i + 1) + ": expected employeeCode,lopDays[,overtimeHours]");
            }
            try {
                entries.add(new AttendanceEntry(r.get(0), Integer.parseInt(r.get(1)),
                        r.size() > 2 && !r.get(2).isBlank() ? new BigDecimal(r.get(2)) : BigDecimal.ZERO));
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("row " + (i + 1) + ": numbers expected");
            }
        }
        return saveAttendance(period, entries, actor);
    }

    public List<Attendance> attendanceFor(String period) {
        props.requireFeature("attendance");
        return attendance.forPeriod(period);
    }

    public Leave requestLeave(String code, String type, LocalDate from, LocalDate to, String reason, String actor) {
        props.requireFeature("leave");
        String t = type == null ? "" : type.toUpperCase();
        if (!LEAVE_TYPES.contains(t)) {
            throw new IllegalArgumentException("type must be one of " + LEAVE_TYPES);
        }
        if (from == null || to == null || to.isBefore(from)) {
            throw new IllegalArgumentException("from and to dates are required and to must not be before from");
        }
        int days = (int) ChronoUnit.DAYS.between(from, to) + 1;
        if (days > 60) {
            throw new IllegalArgumentException("a single request may cover at most 60 days");
        }
        UUID id = attendance.insertLeave(code, t, from, to, days, reason);
        audit.record(actor, "LEAVE_REQUESTED", "EMPLOYEE", code, t + " " + from + ".." + to);
        return attendance.findLeave(id).orElseThrow();
    }

    public List<Leave> listLeave(String code, String status) {
        props.requireFeature("leave");
        return attendance.listLeave(blankToNull(code), blankToNull(status));
    }

    public Leave decideLeave(UUID id, boolean approve, String actor) {
        props.requireFeature("leave");
        Leave l = attendance.findLeave(id).orElseThrow(() -> new Exceptions.NotFound("leave request not found"));
        if (!"PENDING".equals(l.status())) {
            throw new Exceptions.Conflict("request is already " + l.status());
        }
        attendance.decideLeave(id, approve ? "APPROVED" : "REJECTED", actor);
        audit.record(actor, approve ? "LEAVE_APPROVED" : "LEAVE_REJECTED", "EMPLOYEE", l.employeeCode(), l.leaveType() + " " + l.fromDate() + ".." + l.toDate());
        return attendance.findLeave(id).orElseThrow();
    }

    private void requirePending(String status, String requestedBy, String actor) {
        if (!"PENDING".equals(status)) {
            throw new Exceptions.Conflict("request is already " + status);
        }
        if (props.isMakerChecker() && actor.equals(requestedBy)) {
            throw new Exceptions.Conflict("maker-checker: a different payroll admin must decide this request");
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
