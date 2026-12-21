package com.payroll.payroll.service;

import com.payroll.payroll.client.EmployeeClient;
import com.payroll.payroll.client.EmployeeClient.BankDetail;
import com.payroll.payroll.domain.Payslip;
import com.payroll.payroll.domain.PayslipRepository;
import com.payroll.payroll.engine.BankFileGenerator;
import com.payroll.payroll.engine.Reports;
import com.payroll.payroll.engine.Reports.PayRow;
import com.payroll.payroll.engine.VarianceAnalyzer;
import com.payroll.payroll.ledger.Repositories.AttendanceRepository;
import com.payroll.payroll.support.AuditService;
import com.payroll.payroll.support.PayrollProperties;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
public class ReportService {

    private static final List<String> LIVE = List.of("DRAFT", "APPROVED");
    private static final List<String> APPROVED = List.of("APPROVED");

    private final PayslipRepository payslips;
    private final EmployeeClient employeeClient;
    private final AttendanceRepository attendance;
    private final PayrollProperties props;
    private final AuditService audit;

    public ReportService(PayslipRepository payslips, EmployeeClient employeeClient, AttendanceRepository attendance,
                         PayrollProperties props, AuditService audit) {
        this.payslips = payslips;
        this.employeeClient = employeeClient;
        this.attendance = attendance;
        this.props = props;
        this.audit = audit;
    }

    public record Totals(int count, BigDecimal net) {}

    public record Reconciliation(String period, Map<String, Totals> byPaymentStatus, List<String> unpaid) {}

    public record RiskFlag(String employeeCode, String type, String detail) {}

    public List<PayRow> rows(YearMonth period, boolean approvedOnly) {
        props.requireFeature("reports");
        return payslips.findByPayPeriodAndStatusIn(period.toString(), approvedOnly ? APPROVED : LIVE).stream()
                .map(ReportService::toRow).toList();
    }

    public List<VarianceAnalyzer.Flag> variance(YearMonth period, BigDecimal thresholdPct) {
        props.requireFeature("reports");
        var current = payslips.findByPayPeriodAndStatusIn(period.toString(), LIVE).stream().map(ReportService::toVarianceRow).toList();
        var previous = payslips.findByPayPeriodAndStatusIn(period.minusMonths(1).toString(), APPROVED).stream().map(ReportService::toVarianceRow).toList();
        return VarianceAnalyzer.analyse(current, previous, thresholdPct);
    }

    public BankFileGenerator.BankFile bankFile(YearMonth period) {
        props.requireFeature("reports");
        Map<String, BankDetail> bank = bankByCode();
        var instructions = payslips.findByPayPeriodAndStatusIn(period.toString(), APPROVED).stream()
                .filter(s -> !"PAID".equals(s.paymentStatus))
                .map(s -> {
                    BankDetail b = bank.get(s.employeeCode);
                    return new BankFileGenerator.Instruction(s.employeeCode, s.employeeName,
                            b == null ? null : b.accountNumber(), b == null ? null : b.ifsc(), s.netPay,
                            "PAY-" + period + "-" + s.employeeCode);
                }).toList();
        var file = BankFileGenerator.neft(instructions, props.getDebitAccount(), "Salary " + period);
        audit.record("BANK_FILE_GENERATED", "PERIOD", period.toString(), file.count() + " instructions, total " + file.total());
        return file;
    }

    public Reconciliation reconciliation(YearMonth period) {
        Map<String, BigDecimal> sums = new LinkedHashMap<>();
        Map<String, Integer> counts = new LinkedHashMap<>();
        List<String> unpaid = new ArrayList<>();
        for (Payslip s : payslips.findByPayPeriodAndStatusIn(period.toString(), APPROVED)) {
            sums.merge(s.paymentStatus, s.netPay, BigDecimal::add);
            counts.merge(s.paymentStatus, 1, Integer::sum);
            if (!"PAID".equals(s.paymentStatus)) {
                unpaid.add(s.employeeCode);
            }
        }
        Map<String, Totals> out = new LinkedHashMap<>();
        counts.forEach((k, v) -> out.put(k, new Totals(v, sums.get(k))));
        return new Reconciliation(period.toString(), out, unpaid);
    }

    public List<RiskFlag> riskFlags(YearMonth period) {
        props.requireFeature("reports");
        List<RiskFlag> flags = new ArrayList<>();
        var slips = payslips.findByPayPeriodAndStatusIn(period.toString(), LIVE);
        Map<String, BankDetail> bank = bankByCode();

        Map<String, List<String>> byAccount = new HashMap<>();
        for (Payslip s : slips) {
            BankDetail b = bank.get(s.employeeCode);
            if (b == null || b.accountNumber() == null) {
                flags.add(new RiskFlag(s.employeeCode, "NO_BANK_DETAILS", "no bank account on file"));
                continue;
            }
            byAccount.computeIfAbsent(b.accountNumber(), k -> new ArrayList<>()).add(s.employeeCode);
            if (b.bankUpdatedAt() != null) {
                Instant periodEnd = period.atEndOfMonth().atStartOfDay().toInstant(ZoneOffset.UTC);
                long days = ChronoUnit.DAYS.between(b.bankUpdatedAt(), periodEnd);
                if (days >= 0 && days <= 30) {
                    flags.add(new RiskFlag(s.employeeCode, "BANK_CHANGED_RECENTLY", "bank details changed " + days + " day(s) before period end"));
                }
            }
        }
        byAccount.forEach((acc, codes) -> {
            if (codes.size() > 1) {
                codes.forEach(c -> flags.add(new RiskFlag(c, "DUPLICATE_BANK_ACCOUNT", "shared with " + codes.stream().filter(x -> !x.equals(c)).collect(Collectors.joining(", ")))));
            }
        });
        var att = attendance.forPeriod(period.toString());
        if (!att.isEmpty()) {
            var have = att.stream().map(a -> a.employeeCode()).collect(Collectors.toSet());
            for (Payslip s : slips) {
                if (!have.contains(s.employeeCode)) {
                    flags.add(new RiskFlag(s.employeeCode, "NO_ATTENDANCE_RECORD", "attendance exists for others but not for this employee"));
                }
            }
        }
        return flags;
    }

    public String registerCsv(YearMonth p) { return Reports.register(rows(p, false)); }
    public String pfCsv(YearMonth p) { return Reports.pfEcr(rows(p, true)); }
    public String tdsCsv(YearMonth p) { return Reports.tds(rows(p, true)); }
    public String glCsv(YearMonth p) { return Reports.glJournal(rows(p, true), p.toString()); }
    public List<Reports.CostCentreSummary> costCentres(YearMonth p) { return Reports.costCentres(rows(p, false)); }
    public Reports.Liabilities liabilities(YearMonth p) { return Reports.liabilities(rows(p, true)); }

    private Map<String, BankDetail> bankByCode() {
        return employeeClient.bankDetails().stream().collect(Collectors.toMap(BankDetail::employeeCode, b -> b, (a, b) -> a));
    }

    private static PayRow toRow(Payslip s) {
        return new PayRow(s.employeeCode, s.employeeName, s.department, s.costCentre, z(s.basic), z(s.grossPay),
                z(s.providentFund), z(s.esi), z(s.professionalTax), z(s.incomeTax), z(s.loanDeduction),
                z(s.recoveries).add(z(s.noticeRecovery)), z(s.reimbursements).add(z(s.gratuityPayout)), z(s.netPay),
                z(s.employerPf), z(s.employerEsi), z(s.gratuityAccrual));
    }

    private static VarianceAnalyzer.Row toVarianceRow(Payslip s) {
        return new VarianceAnalyzer.Row(s.employeeCode, s.employeeName, z(s.grossPay), z(s.netPay), z(s.incomeTax));
    }

    private static BigDecimal z(BigDecimal v) {
        return v == null ? BigDecimal.ZERO.setScale(2) : v;
    }
}
