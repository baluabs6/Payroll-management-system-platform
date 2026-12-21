package com.payroll.payroll.service;

import com.payroll.payroll.support.AuditService;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class RetentionService {

    private final JdbcClient jdbc;
    private final AuditService audit;

    public RetentionService(JdbcClient jdbc, AuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    public int anonymiseOlderThan(int years, String actor) {
        if (years < 1) {
            throw new IllegalArgumentException("olderThanYears must be at least 1");
        }
        int n = jdbc.sql("""
                UPDATE payslip SET employee_name = 'ANONYMISED', email = NULL
                WHERE generated_at < now() - make_interval(years => :y) AND employee_name <> 'ANONYMISED'""")
                .param("y", years).update();
        audit.record(actor, "PAYSLIPS_ANONYMISED", "PAYSLIP", "*", n + " payslips older than " + years + " years");
        return n;
    }

    public int anonymiseEmployee(String employeeCode, String actor) {
        int n = jdbc.sql("UPDATE payslip SET employee_name = 'ANONYMISED', email = NULL WHERE employee_code = :c")
                .param("c", employeeCode).update();
        audit.record(actor, "EMPLOYEE_PAYSLIPS_ANONYMISED", "EMPLOYEE", employeeCode, n + " payslips");
        return n;
    }
}
