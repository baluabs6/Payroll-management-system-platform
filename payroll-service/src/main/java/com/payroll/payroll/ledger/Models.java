package com.payroll.payroll.ledger;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

public final class Models {
    private Models() {}

    public record Run(UUID id, String payPeriod, String status, String createdBy, OffsetDateTime createdAt,
                      String approvedBy, OffsetDateTime approvedAt, OffsetDateTime lockedAt, OffsetDateTime finishedAt,
                      int totalEmployees, int createdCount, int skippedCount, int failedCount,
                      BigDecimal totalGross, BigDecimal totalNet, String message) {}

    public record AuditEntry(UUID id, OffsetDateTime at, String actor, String action, String entityType,
                             String entityId, String detail) {}

    public record Adjustment(UUID id, String employeeCode, String kind, BigDecimal amount, String description,
                             String status, String payPeriod, String appliedPeriod, String requestedBy,
                             String decidedBy, OffsetDateTime createdAt, OffsetDateTime decidedAt) {}

    public record Loan(UUID id, String employeeCode, String kind, BigDecimal principal, BigDecimal annualRatePct,
                       int tenureMonths, BigDecimal emi, BigDecimal outstanding, String status, String requestedBy,
                       String decidedBy, OffsetDateTime createdAt, OffsetDateTime decidedAt) {}

    public record Attendance(String employeeCode, String payPeriod, int lopDays, BigDecimal overtimeHours) {}

    public record Leave(UUID id, String employeeCode, String leaveType, LocalDate fromDate, LocalDate toDate,
                        int days, String reason, String status, OffsetDateTime requestedAt, String decidedBy,
                        OffsetDateTime decidedAt) {}

    public record Declaration(String employeeCode, String fiscalYear, BigDecimal section80c, BigDecimal section80d,
                              BigDecimal homeLoanInterest, BigDecimal nps80ccd1b, BigDecimal annualRentPaid,
                              boolean metroCity, BigDecimal previousEmployerIncome, BigDecimal previousEmployerTds,
                              OffsetDateTime updatedAt) {}

    public record OutboxRow(UUID id, String eventType, String payload) {}
}
