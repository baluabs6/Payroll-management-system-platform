package com.payroll.payroll.domain;

import jakarta.persistence.*;
import java.io.Serializable;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payslip")
public class Payslip implements Serializable {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    public UUID id;

    @Column(name = "employee_code", nullable = false)
    public String employeeCode;
    public String employeeName;
    public String email;

    @Column(name = "pay_period", nullable = false)
    public String payPeriod;

    public int revision = 1;
    public String status = "DRAFT";
    public String payslipType = "REGULAR";
    public String paymentStatus = "PENDING";
    public String paymentReference;
    public UUID runId;
    public UUID supersedesId;
    public String revisionReason;
    public String createdBy;
    public String approvedBy;
    public Instant approvedAt;

    public String department;
    public String costCentre;
    public String state;
    public String taxRegime = "NEW";
    public String salaryStructure;
    public int workingDays;
    public int paidDays;

    public BigDecimal basic;
    public BigDecimal hra;
    public BigDecimal specialAllowance;
    public BigDecimal grossPay;
    public BigDecimal providentFund;
    public BigDecimal professionalTax;
    public BigDecimal incomeTax;
    public BigDecimal totalDeductions;
    public BigDecimal netPay;

    public BigDecimal conveyance = BigDecimal.ZERO;
    public BigDecimal overtimePay = BigDecimal.ZERO;
    public BigDecimal bonus = BigDecimal.ZERO;
    public BigDecimal arrears = BigDecimal.ZERO;
    public BigDecimal leaveEncashment = BigDecimal.ZERO;
    public BigDecimal reimbursements = BigDecimal.ZERO;
    public BigDecimal gratuityPayout = BigDecimal.ZERO;
    public BigDecimal esi = BigDecimal.ZERO;
    public BigDecimal loanDeduction = BigDecimal.ZERO;
    public BigDecimal recoveries = BigDecimal.ZERO;
    public BigDecimal noticeRecovery = BigDecimal.ZERO;
    public BigDecimal employerPf = BigDecimal.ZERO;
    public BigDecimal employerEsi = BigDecimal.ZERO;
    public BigDecimal gratuityAccrual = BigDecimal.ZERO;
    public BigDecimal projectedAnnualTax = BigDecimal.ZERO;

    public Instant generatedAt = Instant.now();
}
