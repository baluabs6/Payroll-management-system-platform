package com.payroll.payroll.api;

import com.payroll.payroll.ledger.Models.Adjustment;
import com.payroll.payroll.ledger.Models.Attendance;
import com.payroll.payroll.ledger.Models.Leave;
import com.payroll.payroll.ledger.Models.Loan;
import com.payroll.payroll.service.LedgerService;
import com.payroll.payroll.service.LedgerService.AttendanceEntry;
import com.payroll.payroll.support.Actor;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payroll")
public class LedgerController {

    private static final String PAYROLL = "hasRole('PAYROLL_ADMIN')";
    private static final String ADMINS = "hasAnyRole('PAYROLL_ADMIN','HR_ADMIN')";

    private final LedgerService ledger;

    public LedgerController(LedgerService ledger) {
        this.ledger = ledger;
    }

    public record AdjustmentRequest(@NotBlank String employeeCode, @NotBlank String kind, @NotNull BigDecimal amount,
                                    String description, String payPeriod) {}
    public record LoanRequest(@NotBlank String employeeCode, String kind, @NotNull BigDecimal principal,
                              BigDecimal annualRatePct, int tenureMonths) {}
    public record LeaveRequest(@NotBlank String employeeCode, @NotBlank String type, @NotNull LocalDate from,
                               @NotNull LocalDate to, String reason) {}
    public record Decision(boolean approve) {}

    @PostMapping("/adjustments")
    @ResponseStatus(HttpStatus.CREATED)
    public Adjustment requestAdjustment(@RequestBody AdjustmentRequest b, Authentication auth) {
        Actor.requireSelfOrAdmin(auth, b.employeeCode());
        return ledger.requestAdjustment(b.employeeCode(), b.kind(), b.amount(), b.description(), b.payPeriod(),
                Actor.name(auth), Actor.hasRole(auth, "PAYROLL_ADMIN"));
    }

    @GetMapping("/adjustments")
    public List<Adjustment> adjustments(@RequestParam(required = false) String employeeCode,
                                        @RequestParam(required = false) String status, Authentication auth) {
        String code = scope(auth, employeeCode);
        return ledger.listAdjustments(code, status);
    }

    @PostMapping("/adjustments/{id}/decision")
    @PreAuthorize(PAYROLL)
    public Adjustment decideAdjustment(@PathVariable UUID id, @RequestBody Decision d) {
        return ledger.decideAdjustment(id, d.approve(), Actor.current());
    }

    @PostMapping("/loans")
    @ResponseStatus(HttpStatus.CREATED)
    public Loan requestLoan(@RequestBody LoanRequest b, Authentication auth) {
        Actor.requireSelfOrAdmin(auth, b.employeeCode());
        return ledger.requestLoan(b.employeeCode(), b.kind(), b.principal(), b.annualRatePct(), b.tenureMonths(), Actor.name(auth));
    }

    @GetMapping("/loans")
    public List<Loan> loans(@RequestParam(required = false) String employeeCode,
                            @RequestParam(required = false) String status, Authentication auth) {
        return ledger.listLoans(scope(auth, employeeCode), status);
    }

    @PostMapping("/loans/{id}/decision")
    @PreAuthorize(PAYROLL)
    public Loan decideLoan(@PathVariable UUID id, @RequestBody Decision d) {
        return ledger.decideLoan(id, d.approve(), Actor.current());
    }

    @PutMapping("/attendance/{period}")
    @PreAuthorize(ADMINS)
    public Map<String, Integer> saveAttendance(@PathVariable String period, @RequestBody List<AttendanceEntry> entries) {
        return Map.of("saved", ledger.saveAttendance(period, entries, Actor.current()));
    }

    @PostMapping(value = "/attendance/{period}/import", consumes = {"text/csv", "text/plain"})
    @PreAuthorize(ADMINS)
    public Map<String, Integer> importAttendance(@PathVariable String period, @RequestBody String csv) {
        return Map.of("saved", ledger.importAttendance(period, csv, Actor.current()));
    }

    @GetMapping("/attendance/{period}")
    @PreAuthorize(ADMINS)
    public List<Attendance> attendance(@PathVariable String period) {
        return ledger.attendanceFor(period);
    }

    @PostMapping("/leave")
    @ResponseStatus(HttpStatus.CREATED)
    public Leave requestLeave(@RequestBody LeaveRequest b, Authentication auth) {
        Actor.requireSelfOrAdmin(auth, b.employeeCode());
        return ledger.requestLeave(b.employeeCode(), b.type(), b.from(), b.to(), b.reason(), Actor.name(auth));
    }

    @GetMapping("/leave")
    public List<Leave> leave(@RequestParam(required = false) String employeeCode,
                             @RequestParam(required = false) String status, Authentication auth) {
        return ledger.listLeave(scope(auth, employeeCode), status);
    }

    @PostMapping("/leave/{id}/decision")
    @PreAuthorize(ADMINS)
    public Leave decideLeave(@PathVariable UUID id, @RequestBody Decision d) {
        return ledger.decideLeave(id, d.approve(), Actor.current());
    }

    private static String scope(Authentication auth, String requested) {
        if (Actor.isAdmin(auth)) {
            return requested;
        }
        String own = Actor.employeeCode(auth);
        if (own == null) {
            throw new org.springframework.security.access.AccessDeniedException("no employee_code claim");
        }
        return own;
    }
}
