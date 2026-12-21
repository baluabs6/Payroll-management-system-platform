package com.payroll.employee.audit;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

@Document("audit_log")
public class AuditEntry {
    @Id
    public String id;
    public Instant at = Instant.now();
    public String actor;
    public String action;
    @Indexed
    public String employeeCode;
    public String detail;
}
