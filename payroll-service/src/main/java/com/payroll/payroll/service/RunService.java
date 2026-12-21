package com.payroll.payroll.service;

import com.payroll.payroll.client.EmployeeClient;
import com.payroll.payroll.client.EmployeeClient.EmployeeDto;
import com.payroll.payroll.domain.Payslip;
import com.payroll.payroll.domain.PayslipRepository;
import com.payroll.payroll.ledger.Models.Run;
import com.payroll.payroll.ledger.Repositories.OutboxRepository;
import com.payroll.payroll.ledger.Repositories.RunRepository;
import com.payroll.payroll.support.AuditService;
import com.payroll.payroll.support.Exceptions;
import com.payroll.payroll.support.PayrollProperties;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class RunService {

    private static final Logger log = LoggerFactory.getLogger(RunService.class);
    private static final List<String> LIVE = List.of("DRAFT", "APPROVED");
    private static final int PAGE = 500;

    private final EmployeeClient employeeClient;
    private final PayslipRepository payslips;
    private final PayslipFactory factory;
    private final RunRepository runs;
    private final OutboxRepository outbox;
    private final AuditService audit;
    private final PayrollProperties props;
    private final TransactionTemplate tx;
    private final MeterRegistry meters;
    private final ExecutorService executor;
    private final PayslipService payslipService;

    public RunService(EmployeeClient employeeClient, PayslipRepository payslips, PayslipFactory factory,
                      RunRepository runs, OutboxRepository outbox, AuditService audit, PayrollProperties props,
                      TransactionTemplate tx, MeterRegistry meters,
                      ExecutorService payrollExecutor, PayslipService payslipService) {
        this.employeeClient = employeeClient;
        this.payslips = payslips;
        this.factory = factory;
        this.runs = runs;
        this.outbox = outbox;
        this.audit = audit;
        this.props = props;
        this.tx = tx;
        this.meters = meters;
        this.executor = payrollExecutor;
        this.payslipService = payslipService;
    }

    public record PreviewItem(String employeeCode, String employeeName, String outcome, BigDecimal gross,
                              BigDecimal net, BigDecimal tds, int paidDays, int workingDays) {}

    public record RunSummary(UUID runId, String period, String status, boolean dryRun, int total, int created,
                             int skipped, int failed, BigDecimal totalGross, BigDecimal totalNet,
                             List<PreviewItem> items) {}

    public RunSummary run(YearMonth period, boolean dryRun, boolean async, String actor) {
        if (period.isAfter(YearMonth.now())) {
            throw new IllegalArgumentException("Cannot run payroll for a future period: " + period);
        }
        List<EmployeeDto> employees = fetchEmployees();
        if (dryRun) {
            return preview(period, employees);
        }
        UUID runId = UUID.randomUUID();
        try {
            runs.insert(runId, period.toString(), actor);
        } catch (DataIntegrityViolationException e) {
            throw new Exceptions.Conflict("a payroll run for " + period + " is already in progress");
        }
        audit.record(actor, "RUN_STARTED", "RUN", runId.toString(), "period " + period + ", employees " + employees.size());
        boolean background = async || employees.size() > props.getAsyncThreshold();
        if (background) {
            executor.submit(() -> {
                try {
                    process(runId, period, employees, actor);
                } catch (RuntimeException e) {
                    log.error("run {} failed", runId, e);
                    runs.finish(runId, "FAILED", employees.size(), 0, 0, 0, BigDecimal.ZERO, BigDecimal.ZERO, String.valueOf(e.getMessage()));
                }
            });
            return new RunSummary(runId, period.toString(), "RUNNING", false, employees.size(), 0, 0, 0,
                    BigDecimal.ZERO, BigDecimal.ZERO, List.of());
        }
        process(runId, period, employees, actor);
        return summary(runId);
    }

    public RunSummary summary(UUID runId) {
        Run r = runs.find(runId).orElseThrow(() -> new Exceptions.NotFound("run not found: " + runId));
        return new RunSummary(r.id(), r.payPeriod(), r.status(), false, r.totalEmployees(), r.createdCount(),
                r.skippedCount(), r.failedCount(), r.totalGross(), r.totalNet(), List.of());
    }

    public List<Run> recentRuns() {
        return runs.recent(100);
    }

    private RunSummary preview(YearMonth period, List<EmployeeDto> employees) {
        List<PreviewItem> items = new ArrayList<>();
        BigDecimal gross = BigDecimal.ZERO, net = BigDecimal.ZERO;
        int created = 0, skipped = 0;
        for (EmployeeDto emp : employees) {
            if (payslips.findByEmployeeCodeAndPayPeriodAndStatusIn(emp.employeeCode(), period.toString(), LIVE).isPresent()) {
                items.add(new PreviewItem(emp.employeeCode(), emp.fullName(), "EXISTS", null, null, null, 0, 0));
                skipped++;
                continue;
            }
            var c = factory.compute(emp, period, PayslipFactory.Opts.regular());
            if (c.skipReason != null) {
                items.add(new PreviewItem(emp.employeeCode(), emp.fullName(), "SKIP:" + c.skipReason, null, null, null, 0, 0));
                skipped++;
                continue;
            }
            Payslip s = c.slip;
            items.add(new PreviewItem(emp.employeeCode(), emp.fullName(), "WOULD_CREATE", s.grossPay, s.netPay,
                    s.incomeTax, s.paidDays, s.workingDays));
            gross = gross.add(s.grossPay);
            net = net.add(s.netPay);
            created++;
        }
        return new RunSummary(null, period.toString(), "PREVIEW", true, employees.size(), created, skipped, 0, gross, net, items);
    }

    private void process(UUID runId, YearMonth period, List<EmployeeDto> employees, String actor) {
        Timer.Sample timer = Timer.start(meters);
        String p = period.toString();
        int created = 0, skipped = 0, failed = 0;
        BigDecimal gross = BigDecimal.ZERO, net = BigDecimal.ZERO;
        for (EmployeeDto emp : employees) {
            try {
                if (payslips.findByEmployeeCodeAndPayPeriodAndStatusIn(emp.employeeCode(), p, LIVE).isPresent()) {
                    skipped++;
                    continue;
                }
                var c = factory.compute(emp, period, PayslipFactory.Opts.regular());
                if (c.skipReason != null) {
                    skipped++;
                    continue;
                }
                Payslip slip = c.slip;
                slip.runId = runId;
                slip.createdBy = actor;
                slip.status = "DRAFT";
                tx.executeWithoutResult(st -> {
                    payslips.saveAndFlush(slip);
                    factory.applyLedger(c, p);
                });
                created++;
                gross = gross.add(slip.grossPay);
                net = net.add(slip.netPay);
            } catch (DataIntegrityViolationException duplicate) {
                skipped++;
            } catch (RuntimeException e) {
                failed++;
                log.warn("payslip failed for {} {}: {}", emp.employeeCode(), p, e.toString());
                audit.record(actor, "PAYSLIP_FAILED", "PAYSLIP", emp.employeeCode() + ":" + p, e.getMessage());
            }
        }
        runs.finish(runId, "DRAFT", employees.size(), created, skipped, failed, gross, net,
                failed > 0 ? failed + " payslip(s) failed, see audit log" : null);
        meters.counter("payroll.payslips.created").increment(created);
        meters.counter("payroll.payslips.skipped").increment(skipped);
        meters.counter("payroll.payslips.failed").increment(failed);
        timer.stop(meters.timer("payroll.run.duration"));
        log.info("Payroll {} finished: {} created, {} skipped, {} failed", p, created, skipped, failed);
        audit.record(actor, "RUN_FINISHED", "RUN", runId.toString(), created + " created, " + skipped + " skipped, " + failed + " failed");
        if (!props.isApprovalRequired() && created > 0) {
            approve(runId, "system", true);
        }
    }

    public Run approve(UUID runId, String actor, boolean skipMakerChecker) {
        Run run = runs.find(runId).orElseThrow(() -> new Exceptions.NotFound("run not found: " + runId));
        if (!"DRAFT".equals(run.status())) {
            throw new Exceptions.Conflict("only DRAFT runs can be approved (status is " + run.status() + ")");
        }
        if (!skipMakerChecker && props.isMakerChecker() && actor.equals(run.createdBy())) {
            throw new Exceptions.Conflict("maker-checker: a different payroll admin must approve this run");
        }
        List<Payslip> slips = payslips.findByRunIdAndStatus(runId, "DRAFT");
        tx.executeWithoutResult(st -> {
            Instant now = Instant.now();
            for (Payslip s : slips) {
                s.status = "APPROVED";
                s.approvedBy = actor;
                s.approvedAt = now;
                outbox.add("payslip.approved", payslipService.eventJson("payslip.approved", s, null));
            }
            payslips.saveAll(slips);
            runs.markApproved(runId, actor);
        });
        slips.forEach(payslipService::evict);
        audit.record(actor, "RUN_APPROVED", "RUN", runId.toString(), slips.size() + " payslips approved");
        return runs.find(runId).orElse(run);
    }

    public Run lock(UUID runId, String actor) {
        Run run = runs.find(runId).orElseThrow(() -> new Exceptions.NotFound("run not found: " + runId));
        if (!"APPROVED".equals(run.status())) {
            throw new Exceptions.Conflict("only APPROVED runs can be locked (status is " + run.status() + ")");
        }
        runs.markLocked(runId);
        audit.record(actor, "RUN_LOCKED", "RUN", runId.toString(), run.payPeriod());
        return runs.find(runId).orElse(run);
    }

    private List<EmployeeDto> fetchEmployees() {
        List<EmployeeDto> all = new ArrayList<>();
        int page = 0;
        while (true) {
            var batch = employeeClient.search("ALL", page, PAGE);
            if (batch.content() != null) {
                all.addAll(batch.content());
            }
            page++;
            if (batch.content() == null || batch.content().isEmpty() || page >= batch.totalPages()) {
                break;
            }
        }
        return all;
    }

    public Optional<EmployeeDto> employee(String code) {
        return Optional.ofNullable(employeeClient.byCode(code));
    }
}
