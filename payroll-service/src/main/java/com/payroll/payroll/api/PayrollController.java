package com.payroll.payroll.api;

import com.payroll.payroll.domain.Payslip;
import com.payroll.payroll.ledger.Models.Run;
import com.payroll.payroll.service.PayslipService;
import com.payroll.payroll.service.PayslipService.FnfRequest;
import com.payroll.payroll.service.RunService;
import com.payroll.payroll.service.RunService.RunSummary;
import com.payroll.payroll.support.Actor;
import com.payroll.payroll.support.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payroll")
public class PayrollController {

    private static final String PAYROLL = "hasRole('PAYROLL_ADMIN')";
    private static final String OWNER_OR_ADMIN =
            "hasAnyRole('PAYROLL_ADMIN','HR_ADMIN') or authentication.token.claims['employee_code'] == #employeeCode";

    private final RunService runs;
    private final PayslipService payslips;

    public PayrollController(RunService runs, PayslipService payslips) {
        this.runs = runs;
        this.payslips = payslips;
    }

    public record ReviseRequest(@NotBlank String reason, Integer lopDays) {}
    public record ReasonRequest(@NotBlank String reason) {}

    @PostMapping("/run")
    @PreAuthorize(PAYROLL)
    public ResponseEntity<RunSummary> run(@RequestParam String period,
                                          @RequestParam(defaultValue = "false") boolean dryRun,
                                          @RequestParam(defaultValue = "false") boolean async) {
        RunSummary s = runs.run(YearMonth.parse(period), dryRun, async, Actor.current());
        HttpStatus status = dryRun ? HttpStatus.OK : "RUNNING".equals(s.status()) ? HttpStatus.ACCEPTED : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(s);
    }

    @GetMapping("/runs")
    @PreAuthorize(PAYROLL)
    public List<Run> listRuns() {
        return runs.recentRuns();
    }

    @GetMapping("/runs/{id}")
    @PreAuthorize(PAYROLL)
    public RunSummary getRun(@PathVariable UUID id) {
        return runs.summary(id);
    }

    @PostMapping("/runs/{id}/approve")
    @PreAuthorize(PAYROLL)
    public Run approve(@PathVariable UUID id) {
        return runs.approve(id, Actor.current(), false);
    }

    @PostMapping("/runs/{id}/lock")
    @PreAuthorize(PAYROLL)
    public Run lock(@PathVariable UUID id) {
        return runs.lock(id, Actor.current());
    }

    @GetMapping("/periods/{period}")
    @PreAuthorize(PAYROLL)
    public PageResponse<Payslip> forPeriod(@PathVariable String period, @RequestParam(defaultValue = "0") int page,
                                           @RequestParam(defaultValue = "50") int size) {
        return payslips.forPeriod(YearMonth.parse(period), page, size);
    }

    @GetMapping("/payslips/{employeeCode}/{period}")
    @PreAuthorize(OWNER_OR_ADMIN)
    public Payslip payslip(@PathVariable String employeeCode, @PathVariable String period, Authentication auth) {
        return payslips.get(employeeCode, YearMonth.parse(period).toString(), Actor.isAdmin(auth));
    }

    @GetMapping("/payslips/{employeeCode}")
    @PreAuthorize(OWNER_OR_ADMIN)
    public List<Payslip> history(@PathVariable String employeeCode, Authentication auth) {
        return payslips.history(employeeCode, Actor.isAdmin(auth));
    }

    @GetMapping(value = "/payslips/{employeeCode}/{period}/pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    @PreAuthorize(OWNER_OR_ADMIN)
    public ResponseEntity<byte[]> pdf(@PathVariable String employeeCode, @PathVariable String period, Authentication auth) {
        String p = YearMonth.parse(period).toString();
        byte[] body = payslips.pdf(employeeCode, p, Actor.isAdmin(auth));
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"payslip-" + employeeCode + "-" + p + ".pdf\"")
                .contentType(MediaType.APPLICATION_PDF).body(body);
    }

    @GetMapping("/payslips/{employeeCode}/{period}/revisions")
    @PreAuthorize(PAYROLL)
    public List<Payslip> revisions(@PathVariable String employeeCode, @PathVariable String period) {
        return payslips.revisions(employeeCode, YearMonth.parse(period).toString());
    }

    @PostMapping("/payslips/{employeeCode}/{period}/revise")
    @PreAuthorize(PAYROLL)
    public Payslip revise(@PathVariable String employeeCode, @PathVariable String period, @Valid @RequestBody ReviseRequest body) {
        return payslips.revise(employeeCode, YearMonth.parse(period).toString(), body.reason(), body.lopDays(), Actor.current());
    }

    @PostMapping("/payslips/{employeeCode}/{period}/reverse")
    @PreAuthorize(PAYROLL)
    public Payslip reverse(@PathVariable String employeeCode, @PathVariable String period, @Valid @RequestBody ReasonRequest body) {
        return payslips.reverse(employeeCode, YearMonth.parse(period).toString(), body.reason(), Actor.current());
    }

    @PostMapping("/fnf")
    @PreAuthorize(PAYROLL)
    @ResponseStatus(HttpStatus.CREATED)
    public Payslip fullAndFinal(@RequestBody FnfRequest body) {
        return payslips.fullAndFinal(body, Actor.current());
    }
}
