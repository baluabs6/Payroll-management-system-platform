package com.payroll.payroll.service;

public class PayslipNotFoundException extends RuntimeException {
    public PayslipNotFoundException(String employeeCode, String period) {
        super("No payslip for " + employeeCode + " in " + period);
    }
}
