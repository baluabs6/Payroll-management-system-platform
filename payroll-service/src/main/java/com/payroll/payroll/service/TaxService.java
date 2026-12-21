package com.payroll.payroll.service;

import com.payroll.payroll.domain.Payslip;
import com.payroll.payroll.domain.PayslipRepository;
import com.payroll.payroll.engine.Declarations;
import com.payroll.payroll.engine.FiscalYear;
import com.payroll.payroll.engine.PayrollEngine;
import com.payroll.payroll.engine.SalaryStructure;
import com.payroll.payroll.engine.TaxRegime;
import com.payroll.payroll.ledger.Models.Declaration;
import com.payroll.payroll.ledger.Repositories.DeclarationRepository;
import com.payroll.payroll.support.AuditService;
import com.payroll.payroll.support.PayrollProperties;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class TaxService {

    private static final List<String> APPROVED = List.of("APPROVED");

    private final DeclarationRepository declarations;
    private final PayslipRepository payslips;
    private final PayrollProperties props;
    private final AuditService audit;

    public TaxService(DeclarationRepository declarations, PayslipRepository payslips, PayrollProperties props, AuditService audit) {
        this.declarations = declarations;
        this.payslips = payslips;
        this.props = props;
        this.audit = audit;
    }

    public record SimRequest(BigDecimal annualCtc, String state, String structure, Declarations declarations) {}

    public record SimResult(PayrollEngine.Output newRegime, PayrollEngine.Output oldRegime, String recommended,
                            BigDecimal annualTaxSaving) {}

    public record MonthLine(String period, BigDecimal gross, BigDecimal tds, BigDecimal providentFund,
                            BigDecimal professionalTax, BigDecimal net) {}

    public record Summary(String employeeCode, String employeeName, String fiscalYear, String regime,
                          List<MonthLine> months, BigDecimal totalGross, BigDecimal totalTds,
                          BigDecimal totalProvidentFund, BigDecimal totalProfessionalTax, BigDecimal totalNet) {}

    public Declaration getDeclaration(String code, String fy) {
        props.requireFeature("taxDeclarations");
        FiscalYear.parseStart(fy);
        return declarations.find(code, fy).orElse(new Declaration(code, fy, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, false, BigDecimal.ZERO, BigDecimal.ZERO, null));
    }

    public Declaration saveDeclaration(String code, String fy, Declarations d, String actor) {
        props.requireFeature("taxDeclarations");
        FiscalYear.parseStart(fy);
        declarations.upsert(code, fy, d.section80c(), d.section80d(), d.homeLoanInterest(), d.nps80ccd1b(),
                d.annualRentPaid(), d.metroCity(), d.previousEmployerIncome(), d.previousEmployerTds());
        audit.record(actor, "TAX_DECLARATION_SAVED", "EMPLOYEE", code, "financial year " + fy);
        return getDeclaration(code, fy);
    }

    public SimResult simulate(SimRequest req) {
        if (req.annualCtc() == null || req.annualCtc().signum() <= 0) {
            throw new IllegalArgumentException("annualCtc must be positive");
        }
        YearMonth start = FiscalYear.start(YearMonth.now());
        PayrollEngine.Output n = PayrollEngine.compute(input(req, start, TaxRegime.NEW));
        PayrollEngine.Output o = PayrollEngine.compute(input(req, start, TaxRegime.OLD));
        boolean oldBetter = o.projectedAnnualTax().compareTo(n.projectedAnnualTax()) < 0;
        BigDecimal saving = n.projectedAnnualTax().subtract(o.projectedAnnualTax()).abs();
        return new SimResult(n, o, oldBetter ? "OLD" : "NEW", saving);
    }

    private PayrollEngine.Input input(SimRequest req, YearMonth period, TaxRegime regime) {
        var in = new PayrollEngine.Input(req.annualCtc(), period);
        in.regime = regime;
        in.state = req.state() == null ? "" : req.state();
        in.structure = SalaryStructure.byName(req.structure());
        in.declarations = req.declarations() == null ? Declarations.NONE : req.declarations();
        return in;
    }

    public Summary summary(String code, String fy) {
        YearMonth start = FiscalYear.parseStart(fy);
        List<Payslip> slips = payslips.findByEmployeeCodeAndPayPeriodGreaterThanEqualAndPayPeriodLessThanEqualAndStatusIn(
                code, start.toString(), start.plusMonths(11).toString(), APPROVED);
        slips.sort((a, b) -> a.payPeriod.compareTo(b.payPeriod));
        List<MonthLine> months = new ArrayList<>();
        BigDecimal g = BigDecimal.ZERO, t = BigDecimal.ZERO, pf = BigDecimal.ZERO, pt = BigDecimal.ZERO, net = BigDecimal.ZERO;
        for (Payslip s : slips) {
            months.add(new MonthLine(s.payPeriod, s.grossPay, s.incomeTax, s.providentFund, s.professionalTax, s.netPay));
            g = g.add(s.grossPay);
            t = t.add(s.incomeTax);
            pf = pf.add(s.providentFund);
            pt = pt.add(s.professionalTax);
            net = net.add(s.netPay);
        }
        String name = slips.isEmpty() ? null : slips.get(slips.size() - 1).employeeName;
        String regime = slips.isEmpty() ? null : slips.get(slips.size() - 1).taxRegime;
        return new Summary(code, name, fy, regime, months, g, t, pf, pt, net);
    }
}
