package com.payroll.payroll.ledger;

import com.payroll.payroll.ledger.Models.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

public final class Repositories {
    private Repositories() {}

    @Repository
    public static class RunRepository {
        private final JdbcClient jdbc;
        public RunRepository(JdbcClient jdbc) { this.jdbc = jdbc; }

        public void insert(UUID id, String period, String actor) {
            jdbc.sql("INSERT INTO payroll_run(id, pay_period, status, created_by) VALUES (:id, :p, 'RUNNING', :a)")
                    .param("id", id).param("p", period).param("a", actor).update();
        }

        public void finish(UUID id, String status, int total, int created, int skipped, int failed,
                           BigDecimal gross, BigDecimal net, String message) {
            jdbc.sql("""
                    UPDATE payroll_run SET status = :s, finished_at = now(), total_employees = :t, created_count = :c,
                           skipped_count = :k, failed_count = :f, total_gross = :g, total_net = :n, message = :m
                    WHERE id = :id""")
                    .param("s", status).param("t", total).param("c", created).param("k", skipped).param("f", failed)
                    .param("g", gross).param("n", net).param("m", message).param("id", id).update();
        }

        public void markApproved(UUID id, String actor) {
            jdbc.sql("UPDATE payroll_run SET status = 'APPROVED', approved_by = :a, approved_at = now() WHERE id = :id")
                    .param("a", actor).param("id", id).update();
        }

        public void markLocked(UUID id) {
            jdbc.sql("UPDATE payroll_run SET status = 'LOCKED', locked_at = now() WHERE id = :id").param("id", id).update();
        }

        public Optional<Run> find(UUID id) {
            return jdbc.sql("SELECT * FROM payroll_run WHERE id = :id").param("id", id).query(Run.class).optional();
        }

        public List<Run> recent(int limit) {
            return jdbc.sql("SELECT * FROM payroll_run ORDER BY created_at DESC LIMIT :l").param("l", limit).query(Run.class).list();
        }

        public int failStale() {
            return jdbc.sql("UPDATE payroll_run SET status = 'FAILED', finished_at = now(), message = 'interrupted by restart' WHERE status = 'RUNNING' AND created_at < now() - interval '1 hour'").update();
        }
    }

    @Repository
    public static class AuditRepository {
        private final JdbcClient jdbc;
        public AuditRepository(JdbcClient jdbc) { this.jdbc = jdbc; }

        public void insert(String actor, String action, String entityType, String entityId, String detail) {
            jdbc.sql("INSERT INTO audit_log(id, actor, action, entity_type, entity_id, detail) VALUES (:id, :a, :ac, :t, :e, :d)")
                    .param("id", UUID.randomUUID()).param("a", actor).param("ac", action).param("t", entityType)
                    .param("e", entityId).param("d", detail == null ? null : (detail.length() > 1000 ? detail.substring(0, 1000) : detail))
                    .update();
        }

        public List<AuditEntry> recent(String entityId, int limit) {
            if (entityId == null || entityId.isBlank()) {
                return jdbc.sql("SELECT * FROM audit_log ORDER BY at DESC LIMIT :l").param("l", limit).query(AuditEntry.class).list();
            }
            return jdbc.sql("SELECT * FROM audit_log WHERE entity_id = :e ORDER BY at DESC LIMIT :l")
                    .param("e", entityId).param("l", limit).query(AuditEntry.class).list();
        }
    }

    @Repository
    public static class OutboxRepository {
        private final JdbcClient jdbc;
        public OutboxRepository(JdbcClient jdbc) { this.jdbc = jdbc; }

        public void add(String eventType, String payloadJson) {
            jdbc.sql("INSERT INTO outbox_event(id, event_type, payload) VALUES (:id, :t, :p)")
                    .param("id", UUID.randomUUID()).param("t", eventType).param("p", payloadJson).update();
        }

        public List<OutboxRow> claim(int limit) {
            return jdbc.sql("SELECT id, event_type, payload FROM outbox_event WHERE sent_at IS NULL ORDER BY created_at LIMIT :l FOR UPDATE SKIP LOCKED")
                    .param("l", limit).query(OutboxRow.class).list();
        }

        public void markSent(UUID id) {
            jdbc.sql("UPDATE outbox_event SET sent_at = now() WHERE id = :id").param("id", id).update();
        }

        public int purgeSent(int days) {
            return jdbc.sql("DELETE FROM outbox_event WHERE sent_at IS NOT NULL AND sent_at < now() - make_interval(days => :d)")
                    .param("d", days).update();
        }
    }

    @Repository
    public static class AdjustmentRepository {
        private final JdbcClient jdbc;
        public AdjustmentRepository(JdbcClient jdbc) { this.jdbc = jdbc; }

        public UUID insertAdjustment(String code, String kind, BigDecimal amount, String description, String payPeriod, String actor) {
            UUID id = UUID.randomUUID();
            jdbc.sql("INSERT INTO adjustment(id, employee_code, kind, amount, description, status, pay_period, requested_by) VALUES (:id,:c,:k,:a,:d,'PENDING',:p,:r)")
                    .param("id", id).param("c", code).param("k", kind).param("a", amount).param("d", description)
                    .param("p", payPeriod).param("r", actor).update();
            return id;
        }

        public Optional<Adjustment> findAdjustment(UUID id) {
            return jdbc.sql("SELECT * FROM adjustment WHERE id = :id").param("id", id).query(Adjustment.class).optional();
        }

        public List<Adjustment> listAdjustments(String code, String status) {
            return jdbc.sql("""
                    SELECT * FROM adjustment WHERE (CAST(:c AS VARCHAR) IS NULL OR employee_code = :c) AND (CAST(:s AS VARCHAR) IS NULL OR status = :s)
                    ORDER BY created_at DESC LIMIT 500""")
                    .param("c", code).param("s", status).query(Adjustment.class).list();
        }

        public void decideAdjustment(UUID id, String status, String actor) {
            jdbc.sql("UPDATE adjustment SET status = :s, decided_by = :a, decided_at = now() WHERE id = :id AND status = 'PENDING'")
                    .param("s", status).param("a", actor).param("id", id).update();
        }

        public List<Adjustment> dueAdjustments(String code, String period) {
            return jdbc.sql("""
                    SELECT * FROM adjustment WHERE employee_code = :c AND status = 'APPROVED' AND applied_period IS NULL
                      AND (pay_period IS NULL OR pay_period <= :p)""")
                    .param("c", code).param("p", period).query(Adjustment.class).list();
        }

        public void markApplied(UUID id, String period) {
            jdbc.sql("UPDATE adjustment SET applied_period = :p WHERE id = :id").param("p", period).param("id", id).update();
        }

        public UUID insertLoan(String code, String kind, BigDecimal principal, BigDecimal rate, int tenure, BigDecimal emi,
                               BigDecimal outstanding, String actor) {
            UUID id = UUID.randomUUID();
            jdbc.sql("INSERT INTO loan(id, employee_code, kind, principal, annual_rate_pct, tenure_months, emi, outstanding, status, requested_by) VALUES (:id,:c,:k,:p,:r,:t,:e,:o,'PENDING',:a)")
                    .param("id", id).param("c", code).param("k", kind).param("p", principal).param("r", rate)
                    .param("t", tenure).param("e", emi).param("o", outstanding).param("a", actor).update();
            return id;
        }

        public Optional<Loan> findLoan(UUID id) {
            return jdbc.sql("SELECT * FROM loan WHERE id = :id").param("id", id).query(Loan.class).optional();
        }

        public List<Loan> listLoans(String code, String status) {
            return jdbc.sql("""
                    SELECT * FROM loan WHERE (CAST(:c AS VARCHAR) IS NULL OR employee_code = :c) AND (CAST(:s AS VARCHAR) IS NULL OR status = :s)
                    ORDER BY created_at DESC LIMIT 500""")
                    .param("c", code).param("s", status).query(Loan.class).list();
        }

        public void decideLoan(UUID id, String status, String actor) {
            jdbc.sql("UPDATE loan SET status = :s, decided_by = :a, decided_at = now() WHERE id = :id AND status = 'PENDING'")
                    .param("s", status).param("a", actor).param("id", id).update();
        }

        public List<Loan> activeLoans(String code) {
            return jdbc.sql("SELECT * FROM loan WHERE employee_code = :c AND status = 'ACTIVE' AND outstanding > 0")
                    .param("c", code).query(Loan.class).list();
        }

        public void recordUse(String code, String period, String type, UUID refId, BigDecimal amount) {
            jdbc.sql("INSERT INTO ledger_use(id, employee_code, pay_period, ref_type, ref_id, amount) VALUES (:id,:c,:p,:t,:r,:a)")
                    .param("id", UUID.randomUUID()).param("c", code).param("p", period).param("t", type)
                    .param("r", refId).param("a", amount).update();
        }

        public void refundLoans(String code, String period, BigDecimal total) {
            record Used(UUID refId, BigDecimal amount) {}
            List<Used> used = jdbc.sql("SELECT ref_id, SUM(amount) AS amount FROM ledger_use WHERE employee_code = :c AND pay_period = :p AND ref_type = 'LOAN' GROUP BY ref_id")
                    .param("c", code).param("p", period).query(Used.class).list();
            BigDecimal left = total;
            for (Used u : used) {
                BigDecimal amount = u.amount().min(left);
                if (amount.signum() <= 0) continue;
                restoreLoan(u.refId(), amount);
                recordUse(code, period, "LOAN", u.refId(), amount.negate());
                left = left.subtract(amount);
            }
        }

        public void carryForward(String code, String period, BigDecimal amount) {
            UUID id = insertAdjustment(code, "RECOVERY", amount, "Carried forward from " + period,
                    java.time.YearMonth.parse(period).plusMonths(1).toString(), "system");
            decideAdjustment(id, "APPROVED", "system");
            recordUse(code, period, "CARRY", id, amount);
        }

        public void release(String code, String period) {
            record Use(String refType, UUID refId, BigDecimal amount) {}
            List<Use> uses = jdbc.sql("SELECT ref_type, ref_id, amount FROM ledger_use WHERE employee_code = :c AND pay_period = :p")
                    .param("c", code).param("p", period).query(Use.class).list();
            for (Use u : uses) {
                switch (u.refType()) {
                    case "LOAN" -> restoreLoan(u.refId(), u.amount());
                    case "ADJUSTMENT" -> jdbc.sql("UPDATE adjustment SET applied_period = NULL WHERE id = :id")
                            .param("id", u.refId()).update();
                    case "CARRY" -> jdbc.sql("DELETE FROM adjustment WHERE id = :id AND applied_period IS NULL")
                            .param("id", u.refId()).update();
                    default -> { }
                }
            }
            jdbc.sql("DELETE FROM ledger_use WHERE employee_code = :c AND pay_period = :p")
                    .param("c", code).param("p", period).update();
        }

        private void restoreLoan(UUID id, BigDecimal amount) {
            jdbc.sql("UPDATE loan SET outstanding = outstanding + :a, status = CASE WHEN status = 'CLOSED' AND outstanding + :a > 0 THEN 'ACTIVE' ELSE status END WHERE id = :id")
                    .param("a", amount).param("id", id).update();
        }

        public void reduceLoan(UUID id, BigDecimal amount) {
            jdbc.sql("UPDATE loan SET outstanding = GREATEST(outstanding - :a, 0), status = CASE WHEN outstanding - :a <= 0 THEN 'CLOSED' ELSE status END WHERE id = :id")
                    .param("a", amount).param("id", id).update();
        }
    }

    @Repository
    public static class AttendanceRepository {
        private final JdbcClient jdbc;
        public AttendanceRepository(JdbcClient jdbc) { this.jdbc = jdbc; }

        public void upsert(String code, String period, int lopDays, BigDecimal overtimeHours) {
            jdbc.sql("""
                    INSERT INTO attendance(employee_code, pay_period, lop_days, overtime_hours) VALUES (:c,:p,:l,:o)
                    ON CONFLICT (employee_code, pay_period) DO UPDATE SET lop_days = :l, overtime_hours = :o""")
                    .param("c", code).param("p", period).param("l", lopDays).param("o", overtimeHours).update();
        }

        public Optional<Attendance> find(String code, String period) {
            return jdbc.sql("SELECT * FROM attendance WHERE employee_code = :c AND pay_period = :p")
                    .param("c", code).param("p", period).query(Attendance.class).optional();
        }

        public List<Attendance> forPeriod(String period) {
            return jdbc.sql("SELECT * FROM attendance WHERE pay_period = :p ORDER BY employee_code")
                    .param("p", period).query(Attendance.class).list();
        }

        public UUID insertLeave(String code, String type, LocalDate from, LocalDate to, int days, String reason) {
            UUID id = UUID.randomUUID();
            jdbc.sql("INSERT INTO leave_request(id, employee_code, leave_type, from_date, to_date, days, reason, status) VALUES (:id,:c,:t,:f,:to,:d,:r,'PENDING')")
                    .param("id", id).param("c", code).param("t", type).param("f", from).param("to", to)
                    .param("d", days).param("r", reason).update();
            return id;
        }

        public Optional<Leave> findLeave(UUID id) {
            return jdbc.sql("SELECT * FROM leave_request WHERE id = :id").param("id", id).query(Leave.class).optional();
        }

        public List<Leave> listLeave(String code, String status) {
            return jdbc.sql("""
                    SELECT * FROM leave_request WHERE (CAST(:c AS VARCHAR) IS NULL OR employee_code = :c) AND (CAST(:s AS VARCHAR) IS NULL OR status = :s)
                    ORDER BY requested_at DESC LIMIT 500""")
                    .param("c", code).param("s", status).query(Leave.class).list();
        }

        public void decideLeave(UUID id, String status, String actor) {
            jdbc.sql("UPDATE leave_request SET status = :s, decided_by = :a, decided_at = now() WHERE id = :id AND status = 'PENDING'")
                    .param("s", status).param("a", actor).param("id", id).update();
        }

        public List<Leave> approvedUnpaid(String code, LocalDate from, LocalDate to) {
            return jdbc.sql("""
                    SELECT * FROM leave_request WHERE employee_code = :c AND status = 'APPROVED' AND leave_type = 'UNPAID'
                      AND from_date <= :to AND to_date >= :f""")
                    .param("c", code).param("f", from).param("to", to).query(Leave.class).list();
        }
    }

    @Repository
    public static class DeclarationRepository {
        private final JdbcClient jdbc;
        public DeclarationRepository(JdbcClient jdbc) { this.jdbc = jdbc; }

        public Optional<Declaration> find(String code, String fy) {
            return jdbc.sql("SELECT * FROM tax_declaration WHERE employee_code = :c AND fiscal_year = :f")
                    .param("c", code).param("f", fy).query(Declaration.class).optional();
        }

        public void upsert(String code, String fy, BigDecimal c80, BigDecimal d80, BigDecimal home, BigDecimal nps,
                           BigDecimal rent, boolean metro, BigDecimal prevIncome, BigDecimal prevTds) {
            jdbc.sql("""
                    INSERT INTO tax_declaration(employee_code, fiscal_year, section80c, section80d, home_loan_interest, nps80ccd1b, annual_rent_paid, metro_city, previous_employer_income, previous_employer_tds)
                    VALUES (:c,:f,:a,:b,:h,:n,:r,:m,:pi,:pt)
                    ON CONFLICT (employee_code, fiscal_year) DO UPDATE SET section80c = :a, section80d = :b,
                      home_loan_interest = :h, nps80ccd1b = :n, annual_rent_paid = :r, metro_city = :m,
                      previous_employer_income = :pi, previous_employer_tds = :pt, updated_at = now()""")
                    .param("c", code).param("f", fy).param("a", c80).param("b", d80).param("h", home).param("n", nps)
                    .param("r", rent).param("m", metro).param("pi", prevIncome).param("pt", prevTds).update();
        }
    }
}
