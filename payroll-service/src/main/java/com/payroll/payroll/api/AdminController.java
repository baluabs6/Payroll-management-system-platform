package com.payroll.payroll.api;

import com.payroll.payroll.engine.SalaryStructure;
import com.payroll.payroll.ledger.Models.AuditEntry;
import com.payroll.payroll.service.RetentionService;
import com.payroll.payroll.support.Actor;
import com.payroll.payroll.support.AuditService;
import com.payroll.payroll.support.PayrollProperties;
import java.util.List;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payroll")
public class AdminController {

    private final AuditService audit;
    private final RetentionService retention;
    private final PayrollProperties props;

    public AdminController(AuditService audit, RetentionService retention, PayrollProperties props) {
        this.audit = audit;
        this.retention = retention;
        this.props = props;
    }

    @GetMapping("/audit")
    @PreAuthorize("hasAnyRole('PAYROLL_ADMIN','HR_ADMIN')")
    public List<AuditEntry> audit(@RequestParam(required = false) String entityId, @RequestParam(defaultValue = "100") int limit) {
        return audit.recent(entityId, limit);
    }

    @PostMapping("/retention/anonymise")
    @PreAuthorize("hasRole('PAYROLL_ADMIN')")
    public Map<String, Integer> anonymise(@RequestParam(required = false) Integer olderThanYears) {
        int years = olderThanYears != null ? olderThanYears : props.getRetentionYears();
        return Map.of("anonymised", retention.anonymiseOlderThan(years, Actor.current()));
    }

    @PostMapping("/retention/employees/{employeeCode}")
    @PreAuthorize("hasAnyRole('PAYROLL_ADMIN','HR_ADMIN')")
    public Map<String, Integer> anonymiseEmployee(@PathVariable String employeeCode) {
        return Map.of("anonymised", retention.anonymiseEmployee(employeeCode, Actor.current()));
    }

    @GetMapping("/features")
    public Map<String, Object> features() {
        var f = props.getFeatures();
        return Map.of(
                "loans", f.isLoans(), "adjustments", f.isAdjustments(), "leave", f.isLeave(),
                "attendance", f.isAttendance(), "reports", f.isReports(), "taxDeclarations", f.isTaxDeclarations(),
                "approvalRequired", props.isApprovalRequired(), "makerChecker", props.isMakerChecker(),
                "company", props.getCompany());
    }

    @GetMapping("/structures")
    public Map<String, SalaryStructure> structures() {
        return SalaryStructure.all();
    }
}
