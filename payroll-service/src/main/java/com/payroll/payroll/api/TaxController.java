package com.payroll.payroll.api;

import com.payroll.payroll.engine.Declarations;
import com.payroll.payroll.ledger.Models.Declaration;
import com.payroll.payroll.service.TaxService;
import com.payroll.payroll.support.Actor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payroll/tax")
public class TaxController {

    private static final String OWNER_OR_ADMIN =
            "hasAnyRole('PAYROLL_ADMIN','HR_ADMIN') or authentication.token.claims['employee_code'] == #employeeCode";

    private final TaxService tax;

    public TaxController(TaxService tax) {
        this.tax = tax;
    }

    @PostMapping("/simulate")
    public TaxService.SimResult simulate(@RequestBody TaxService.SimRequest body) {
        return tax.simulate(body);
    }

    @GetMapping("/declarations/{employeeCode}/{fy}")
    @PreAuthorize(OWNER_OR_ADMIN)
    public Declaration declaration(@PathVariable String employeeCode, @PathVariable String fy) {
        return tax.getDeclaration(employeeCode, fy);
    }

    @PutMapping("/declarations/{employeeCode}/{fy}")
    @PreAuthorize(OWNER_OR_ADMIN)
    public Declaration saveDeclaration(@PathVariable String employeeCode, @PathVariable String fy, @RequestBody Declarations body) {
        return tax.saveDeclaration(employeeCode, fy, body, Actor.current());
    }

    @GetMapping("/summary/{employeeCode}/{fy}")
    @PreAuthorize(OWNER_OR_ADMIN)
    public TaxService.Summary summary(@PathVariable String employeeCode, @PathVariable String fy) {
        return tax.summary(employeeCode, fy);
    }

    @GetMapping({"/form130/{employeeCode}/{fy}", "/form16/{employeeCode}/{fy}"})
    @PreAuthorize(OWNER_OR_ADMIN)
    public TaxService.Summary form16(@PathVariable String employeeCode, @PathVariable String fy, Authentication auth) {
        return tax.summary(employeeCode, fy);
    }
}
