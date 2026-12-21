package com.payroll.payroll.api;

import com.payroll.payroll.engine.BankFileGenerator;
import com.payroll.payroll.engine.Reports;
import com.payroll.payroll.engine.VarianceAnalyzer;
import com.payroll.payroll.service.PayslipService;
import com.payroll.payroll.service.PayslipService.PaymentUpdate;
import com.payroll.payroll.service.ReportService;
import com.payroll.payroll.support.Actor;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payroll/periods/{period}")
@PreAuthorize("hasRole('PAYROLL_ADMIN')")
public class ReportController {

    private final ReportService reports;
    private final PayslipService payslips;

    public ReportController(ReportService reports, PayslipService payslips) {
        this.reports = reports;
        this.payslips = payslips;
    }

    @GetMapping("/variance")
    public List<VarianceAnalyzer.Flag> variance(@PathVariable String period, @RequestParam(defaultValue = "10") BigDecimal threshold) {
        return reports.variance(YearMonth.parse(period), threshold);
    }

    @GetMapping("/risk-flags")
    public List<ReportService.RiskFlag> risk(@PathVariable String period) {
        return reports.riskFlags(YearMonth.parse(period));
    }

    @GetMapping("/bank-file")
    public ResponseEntity<String> bankFile(@PathVariable String period) {
        BankFileGenerator.BankFile f = reports.bankFile(YearMonth.parse(period));
        return csv("bank-file-" + period + ".csv", f.csv(), Map.of(
                "X-Instruction-Count", String.valueOf(f.count()),
                "X-Total-Amount", f.total().toPlainString(),
                "X-Missing-Bank-Details", String.join(";", f.missingBankDetails())));
    }

    @PostMapping("/payments")
    public Map<String, Object> payments(@PathVariable String period, @RequestBody List<PaymentUpdate> updates) {
        int n = payslips.markPayments(YearMonth.parse(period).toString(), updates, Actor.current());
        return Map.of("updated", n);
    }

    @GetMapping("/reconciliation")
    public ReportService.Reconciliation reconciliation(@PathVariable String period) {
        return reports.reconciliation(YearMonth.parse(period));
    }

    @GetMapping("/reports/register")
    public ResponseEntity<String> register(@PathVariable String period) {
        return csv("register-" + period + ".csv", reports.registerCsv(YearMonth.parse(period)), Map.of());
    }

    @GetMapping("/reports/pf-ecr")
    public ResponseEntity<String> pf(@PathVariable String period) {
        return csv("pf-" + period + ".csv", reports.pfCsv(YearMonth.parse(period)), Map.of());
    }

    @GetMapping("/reports/tds")
    public ResponseEntity<String> tds(@PathVariable String period) {
        return csv("tds-" + period + ".csv", reports.tdsCsv(YearMonth.parse(period)), Map.of());
    }

    @GetMapping("/reports/gl-journal")
    public ResponseEntity<String> gl(@PathVariable String period) {
        return csv("gl-journal-" + period + ".csv", reports.glCsv(YearMonth.parse(period)), Map.of());
    }

    @GetMapping("/reports/cost-centres")
    public List<Reports.CostCentreSummary> costCentres(@PathVariable String period) {
        return reports.costCentres(YearMonth.parse(period));
    }

    @GetMapping("/reports/liabilities")
    public Reports.Liabilities liabilities(@PathVariable String period) {
        return reports.liabilities(YearMonth.parse(period));
    }

    private static ResponseEntity<String> csv(String filename, String body, Map<String, String> extra) {
        var b = ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .header(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS, "Content-Disposition,X-Instruction-Count,X-Total-Amount,X-Missing-Bank-Details")
                .contentType(MediaType.parseMediaType("text/csv"));
        extra.forEach(b::header);
        return b.body(body);
    }
}
