package com.payroll.ai;

import java.math.BigDecimal;

public record PayslipData(String payPeriod, BigDecimal basic, BigDecimal hra, BigDecimal conveyance,
                          BigDecimal specialAllowance, BigDecimal overtimePay, BigDecimal bonus, BigDecimal arrears,
                          BigDecimal leaveEncashment, BigDecimal reimbursements, BigDecimal grossPay,
                          BigDecimal providentFund, BigDecimal esi, BigDecimal professionalTax, BigDecimal incomeTax,
                          BigDecimal loanDeduction, BigDecimal recoveries, BigDecimal noticeRecovery,
                          BigDecimal totalDeductions, BigDecimal netPay, int paidDays, int workingDays,
                          String taxRegime, int revision) {}
