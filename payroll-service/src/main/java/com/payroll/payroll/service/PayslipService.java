package com.payroll.payroll.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.payroll.payroll.client.EmployeeClient;
import com.payroll.payroll.client.EmployeeClient.EmployeeDto;
import com.payroll.payroll.domain.Payslip;
import com.payroll.payroll.domain.PayslipRepository;
import com.payroll.payroll.engine.PayrollEngine;
import com.payroll.payroll.engine.PayslipPdf;
import com.payroll.payroll.engine.SalaryStructure;
import com.payroll.payroll.ledger.Repositories.OutboxRepository;
import com.payroll.payroll.ledger.Repositories.RunRepository;
import com.payroll.payroll.support.AuditService;
import com.payroll.payroll.support.Exceptions;
import com.payroll.payroll.support.PageResponse;
import com.payroll.payroll.support.PayrollProperties;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class PayslipService {

    private static final Logger log = LoggerFactory.getLogger(PayslipService.class);
    static final List<String> LIVE = List.of("DRAFT", "APPROVED");
    private static final List<String> APPROVED = List.of("APPROVED");
    private static final List<String> PAYMENT_STATES = List.of("PENDING", "PAID", "FAILED", "RETURNED");
    private static final String CACHE = "payslips";

    private final PayslipRepository payslips;
    private final PayslipFactory factory;
    private final EmployeeClient employeeClient;
    private final RunRepository runs;
    private final OutboxRepository outbox;
    private final AuditService audit;
    private final TransactionTemplate tx;
    private final ObjectMapper mapper;
    private final CacheManager cacheManager;
    private final PayrollProperties props;

    public PayslipService(PayslipRepository payslips, PayslipFactory factory, EmployeeClient employeeClient,
                          RunRepository runs, OutboxRepository outbox, AuditService audit, TransactionTemplate tx,
                          ObjectMapper mapper, CacheManager cacheManager, PayrollProperties props) {
        this.payslips = payslips;
        this.factory = factory;
        this.employeeClient = employeeClient;
        this.runs = runs;
        this.outbox = outbox;
        this.audit = audit;
        this.tx = tx;
        this.mapper = mapper;
        this.cacheManager = cacheManager;
        this.props = props;
    }

    public Payslip get(String code, String period, boolean includeDrafts) {
        String key = code + ":" + period;
        if (!includeDrafts) {
            Payslip hit = cacheGet(key);
            if (hit != null) {
                return hit;
            }
            Payslip s = payslips.findByEmployeeCodeAndPayPeriodAndStatusIn(code, period, APPROVED)
                    .orElseThrow(() -> new PayslipNotFoundException(code, period));
            cachePut(key, s);
            return s;
        }
        return payslips.findByEmployeeCodeAndPayPeriodAndStatusIn(code, period, LIVE)
                .orElseThrow(() -> new PayslipNotFoundException(code, period));
    }

    public List<Payslip> history(String code, boolean includeDrafts) {
        return payslips.findByEmployeeCodeAndStatusInOrderByPayPeriodDesc(code, includeDrafts ? LIVE : APPROVED);
    }

    public List<Payslip> revisions(String code, String period) {
        return payslips.findByEmployeeCodeAndPayPeriodOrderByRevisionDesc(code, period);
    }

    public PageResponse<Payslip> forPeriod(YearMonth period, int page, int size) {
        var pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 500)), Sort.by("employeeCode"));
        return PageResponse.of(payslips.findByPayPeriodAndStatusIn(period.toString(), LIVE, pageable));
    }

    public List<Payslip> allForPeriod(YearMonth period) {
        return payslips.findByPayPeriodAndStatusIn(period.toString(), LIVE);
    }

    public Payslip revise(String code, String period, String reason, Integer lopOverride, String actor) {
        Payslip old = payslips.findByEmployeeCodeAndPayPeriodAndStatusIn(code, period, LIVE)
                .orElseThrow(() -> new PayslipNotFoundException(code, period));
        assertNotLocked(old);
        EmployeeDto emp = employeeClient.byCode(code);
        var c = factory.compute(emp, YearMonth.parse(period),
                new PayslipFactory.Opts(lopOverride, null, null, null, null, old, old.payslipType));
        if (c.skipReason != null) {
            throw new IllegalArgumentException("cannot recompute this payslip: " + c.skipReason);
        }
        return supersede(old, c, reason, actor, "payslip.revised");
    }

    public Payslip reverse(String code, String period, String reason, String actor) {
        Payslip old = payslips.findByEmployeeCodeAndPayPeriodAndStatusIn(code, period, LIVE)
                .orElseThrow(() -> new PayslipNotFoundException(code, period));
        assertNotLocked(old);
        boolean wasApproved = "APPROVED".equals(old.status);
        tx.executeWithoutResult(st -> {
            old.status = "REVERSED";
            old.revisionReason = reason;
            payslips.saveAndFlush(old);
            factory.releaseLedger(code, period);
            if (wasApproved) {
                outbox.add("payslip.reversed", eventJson("payslip.reversed", old, old.netPay));
            }
        });
        evict(old);
        audit.record(actor, "PAYSLIP_REVERSED", "PAYSLIP", code + ":" + period, reason);
        return old;
    }

    public record FnfRequest(String employeeCode, LocalDate lastWorkingDay, BigDecimal leaveEncashmentDays,
                             BigDecimal noticeShortfallDays, BigDecimal yearsOfService) {}

    public Payslip fullAndFinal(FnfRequest req, String actor) {
        if (req.employeeCode() == null || req.lastWorkingDay() == null) {
            throw new IllegalArgumentException("employeeCode and lastWorkingDay are required");
        }
        EmployeeDto emp = employeeClient.byCode(req.employeeCode());
        YearMonth period = YearMonth.from(req.lastWorkingDay());
        BigDecimal ctc = emp.ctcFor(period);
        if (ctc == null || ctc.signum() <= 0) {
            throw new IllegalArgumentException("employee has no CTC for " + period);
        }
        var full = new PayrollEngine.Input(ctc, period);
        full.structure = SalaryStructure.byName(emp.salaryStructure());
        PayrollEngine.Output month = PayrollEngine.compute(full);
        BigDecimal leaveEnc = money(month.basic().divide(BigDecimal.valueOf(30), 6, RoundingMode.HALF_UP).multiply(nz(req.leaveEncashmentDays())));
        BigDecimal notice = money(month.grossPay().divide(BigDecimal.valueOf(30), 6, RoundingMode.HALF_UP).multiply(nz(req.noticeShortfallDays())));
        BigDecimal gratuity = BigDecimal.ZERO;
        if (req.yearsOfService() != null && req.yearsOfService().compareTo(BigDecimal.valueOf(5)) >= 0) {
            gratuity = money(month.basic().add(month.specialAllowance()).multiply(BigDecimal.valueOf(15)).divide(BigDecimal.valueOf(26), 6, RoundingMode.HALF_UP)
                    .multiply(req.yearsOfService())).min(BigDecimal.valueOf(2_000_000).setScale(2));
        }
        String p = period.toString();
        Payslip existing = payslips.findByEmployeeCodeAndPayPeriodAndStatusIn(req.employeeCode(), p, LIVE).orElse(null);
        if (existing != null) {
            assertNotLocked(existing);
        }
        var opts = new PayslipFactory.Opts(null, req.lastWorkingDay(), leaveEnc, notice, gratuity, existing, "FNF");
        var c = factory.compute(emp, period, opts);
        if (c.skipReason != null) {
            throw new IllegalArgumentException("cannot settle: " + c.skipReason);
        }
        if (existing != null) {
            return supersede(existing, c, "Full and final settlement, last working day " + req.lastWorkingDay(), actor, "payslip.revised");
        }
        UUID runId = UUID.randomUUID();
        runs.insert(runId, p, actor);
        runs.finish(runId, "DRAFT", 1, 1, 0, 0, c.slip.grossPay, c.slip.netPay, "full and final settlement");
        c.slip.runId = runId;
        c.slip.createdBy = actor;
        c.slip.status = "DRAFT";
        tx.executeWithoutResult(st -> {
            payslips.saveAndFlush(c.slip);
            factory.applyLedger(c, p);
        });
        audit.record(actor, "FNF_CREATED", "PAYSLIP", req.employeeCode() + ":" + p, "last working day " + req.lastWorkingDay());
        return c.slip;
    }

    private Payslip supersede(Payslip old, PayslipFactory.Computed c, String reason, String actor, String eventType) {
        Payslip fresh = c.slip;
        fresh.revision = old.revision + 1;
        fresh.supersedesId = old.id;
        fresh.revisionReason = reason;
        fresh.runId = old.runId;
        fresh.createdBy = actor;
        fresh.status = old.status;
        BigDecimal previousNet = old.netPay;
        if ("APPROVED".equals(old.status)) {
            fresh.approvedBy = old.approvedBy;
            fresh.approvedAt = old.approvedAt;
        }
        tx.executeWithoutResult(st -> {
            old.status = "SUPERSEDED";
            payslips.saveAndFlush(old);
            payslips.saveAndFlush(fresh);
            factory.applyLedger(c, fresh.payPeriod);
            if ("APPROVED".equals(fresh.status)) {
                outbox.add(eventType, eventJson(eventType, fresh, previousNet));
            }
        });
        evict(fresh);
        audit.record(actor, "PAYSLIP_REVISED", "PAYSLIP", fresh.employeeCode + ":" + fresh.payPeriod,
                "revision " + fresh.revision + ", net " + previousNet + " -> " + fresh.netPay + ". " + reason);
        return fresh;
    }

    private void assertNotLocked(Payslip s) {
        if (s.runId != null) {
            runs.find(s.runId).filter(r -> "LOCKED".equals(r.status())).ifPresent(r -> {
                throw new Exceptions.Conflict("the payroll run is LOCKED; correct this through an adjustment in the next period");
            });
        }
    }

    public record PaymentUpdate(String employeeCode, String status, String reference) {}

    public int markPayments(String period, List<PaymentUpdate> updates, String actor) {
        int changed = 0;
        for (PaymentUpdate u : updates) {
            String status = u.status() == null ? "" : u.status().toUpperCase();
            if (!PAYMENT_STATES.contains(status)) {
                throw new IllegalArgumentException("payment status must be one of " + PAYMENT_STATES);
            }
            var slip = payslips.findByEmployeeCodeAndPayPeriodAndStatusIn(u.employeeCode(), period, APPROVED);
            if (slip.isPresent()) {
                Payslip s = slip.get();
                s.paymentStatus = status;
                s.paymentReference = u.reference();
                payslips.save(s);
                evict(s);
                changed++;
            }
        }
        audit.record(actor, "PAYMENTS_UPDATED", "PERIOD", period, changed + " payslips");
        return changed;
    }

    public byte[] pdf(String code, String period, boolean includeDrafts) {
        Payslip s = get(code, period, includeDrafts);
        List<PayslipPdf.Line> earnings = new ArrayList<>();
        earnings.add(new PayslipPdf.Line("Basic", nz(s.basic)));
        addIfPositive(earnings, "HRA", s.hra);
        addIfPositive(earnings, "Conveyance", s.conveyance);
        addIfPositive(earnings, "Special allowance", s.specialAllowance);
        addIfPositive(earnings, "Overtime", s.overtimePay);
        addIfPositive(earnings, "Bonus", s.bonus);
        addIfPositive(earnings, "Arrears", s.arrears);
        addIfPositive(earnings, "Leave encashment", s.leaveEncashment);
        addIfPositive(earnings, "Reimbursements", s.reimbursements);
        addIfPositive(earnings, "Gratuity", s.gratuityPayout);
        List<PayslipPdf.Line> deductions = new ArrayList<>();
        addIfPositive(deductions, "Provident fund", s.providentFund);
        addIfPositive(deductions, "ESI", s.esi);
        addIfPositive(deductions, "Professional tax", s.professionalTax);
        addIfPositive(deductions, "Income tax (TDS)", s.incomeTax);
        addIfPositive(deductions, "Loan / advance", s.loanDeduction);
        addIfPositive(deductions, "Recoveries", s.recoveries);
        addIfPositive(deductions, "Notice recovery", s.noticeRecovery);
        var view = new PayslipPdf.View(props.getCompany(), s.payPeriod, s.employeeCode, s.employeeName, s.department,
                null, s.paidDays, s.workingDays, s.revision, s.status, earnings, deductions, nz(s.netPay));
        return PayslipPdf.render(view);
    }

    private static void addIfPositive(List<PayslipPdf.Line> l, String label, BigDecimal v) {
        if (v != null && v.signum() > 0) {
            l.add(new PayslipPdf.Line(label, v));
        }
    }

    public String eventJson(String type, Payslip s, BigDecimal previousNet) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("eventType", type);
        e.put("employeeCode", s.employeeCode);
        e.put("employeeName", s.employeeName);
        e.put("email", s.email);
        e.put("payPeriod", s.payPeriod);
        e.put("netPay", s.netPay);
        e.put("revision", s.revision);
        e.put("previousNetPay", previousNet);
        try {
            return mapper.writeValueAsString(e);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException(ex);
        }
    }

    public void evict(Payslip s) {
        try {
            Cache cache = cacheManager.getCache(CACHE);
            if (cache != null) {
                cache.evict(s.employeeCode + ":" + s.payPeriod);
            }
        } catch (RuntimeException e) {
            log.warn("cache evict failed: {}", e.getMessage());
        }
    }

    private Payslip cacheGet(String key) {
        try {
            Cache cache = cacheManager.getCache(CACHE);
            return cache == null ? null : cache.get(key, Payslip.class);
        } catch (RuntimeException e) {
            log.debug("cache read failed: {}", e.getMessage());
            return null;
        }
    }

    private void cachePut(String key, Payslip s) {
        try {
            Cache cache = cacheManager.getCache(CACHE);
            if (cache != null) {
                cache.put(key, s);
            }
        } catch (RuntimeException e) {
            log.debug("cache write failed: {}", e.getMessage());
        }
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO.setScale(2) : v;
    }

    private static BigDecimal money(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }
}
