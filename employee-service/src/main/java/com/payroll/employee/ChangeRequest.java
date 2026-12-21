package com.payroll.employee;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

@Document("change_requests")
public class ChangeRequest {
    @Id
    public String id;
    public String employeeCode;
    public String type;
    public LocalDate effectiveFrom;
    public BigDecimal annualCtc;
    @JsonIgnore
    public String bankAccountEncrypted;
    public String bankAccountLast4;
    public String bankIfsc;
    public String note;
    public String status = "PENDING";
    public String requestedBy;
    public Instant requestedAt = Instant.now();
    public String decidedBy;
    public Instant decidedAt;
}
