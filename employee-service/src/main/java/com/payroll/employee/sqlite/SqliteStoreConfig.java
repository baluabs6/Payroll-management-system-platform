package com.payroll.employee.sqlite;

import com.payroll.employee.ChangeRequest;
import com.payroll.employee.ChangeRequestRepository;
import com.payroll.employee.Employee;
import com.payroll.employee.EmployeeRepository;
import com.payroll.employee.audit.AuditEntry;
import com.payroll.employee.audit.AuditService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration
@Profile("sqlite")
public class SqliteStoreConfig {

    @Bean
    SqliteDocStore sqliteDocStore(@Value("${sqlite.employee.path:./data/employee-service.sqlite}") String path) {
        return new SqliteDocStore(path);
    }

    @Bean
    EmployeeRepository employeeRepository(SqliteDocStore store) {
        return store.repository(EmployeeRepository.class, Employee.class, "employees");
    }

    @Bean
    ChangeRequestRepository changeRequestRepository(SqliteDocStore store) {
        return store.repository(ChangeRequestRepository.class, ChangeRequest.class, "change_requests");
    }

    @Bean
    AuditService.AuditRepository auditRepository(SqliteDocStore store) {
        return store.repository(AuditService.AuditRepository.class, AuditEntry.class, "audit_log");
    }
}
