package com.payroll.payroll.engine;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class Reports {
    private Reports() {}

    public record PayRow(String employeeCode, String employeeName, String department, String costCentre,
                         BigDecimal basic, BigDecimal gross, BigDecimal pf, BigDecimal esi, BigDecimal professionalTax,
                         BigDecimal tds, BigDecimal loan, BigDecimal otherDeductions, BigDecimal reimbursements,
                         BigDecimal net, BigDecimal employerPf, BigDecimal employerEsi, BigDecimal gratuityAccrual) {}

    public record CostCentreSummary(String costCentre, int headcount, BigDecimal gross, BigDecimal net, BigDecimal employerCost) {}

    public record Liabilities(BigDecimal employeePf, BigDecimal employerPf, BigDecimal employeeEsi,
                              BigDecimal employerEsi, BigDecimal professionalTax, BigDecimal tds,
                              BigDecimal gratuityAccrual, BigDecimal netSalaryPayable) {}

    public static String register(List<PayRow> rows) {
        StringBuilder sb = new StringBuilder(Csv.row("EmployeeCode", "Name", "Department", "CostCentre", "Gross", "PF",
                "ESI", "ProfessionalTax", "TDS", "LoanRecovery", "OtherDeductions", "Reimbursements", "NetPay"));
        for (PayRow r : rows) {
            sb.append(Csv.row(r.employeeCode(), r.employeeName(), r.department(), r.costCentre(), r.gross(), r.pf(),
                    r.esi(), r.professionalTax(), r.tds(), r.loan(), r.otherDeductions(), r.reimbursements(), r.net()));
        }
        return sb.toString();
    }

    public static String pfEcr(List<PayRow> rows) {
        StringBuilder sb = new StringBuilder(Csv.row("EmployeeCode", "Name", "GrossWages", "EpfWages", "EpfEmployee",
                "EpsEmployer", "EpfEmployerDiff"));
        for (PayRow r : rows) {
            BigDecimal epfWages = r.pf().divide(new BigDecimal("0.12"), 0, java.math.RoundingMode.HALF_UP);
            BigDecimal eps = epfWages.multiply(new BigDecimal("0.0833")).setScale(2, RoundingMode.HALF_UP);
            sb.append(Csv.row(r.employeeCode(), r.employeeName(), r.gross(), epfWages, r.pf(), eps,
                    r.employerPf().subtract(eps)));
        }
        return sb.toString();
    }

    public static String tds(List<PayRow> rows) {
        StringBuilder sb = new StringBuilder(Csv.row("EmployeeCode", "Name", "GrossPay", "TdsDeducted"));
        for (PayRow r : rows) {
            sb.append(Csv.row(r.employeeCode(), r.employeeName(), r.gross(), r.tds()));
        }
        return sb.toString();
    }

    public static List<CostCentreSummary> costCentres(List<PayRow> rows) {
        Map<String, List<PayRow>> by = new LinkedHashMap<>();
        for (PayRow r : rows) {
            by.computeIfAbsent(cc(r), k -> new ArrayList<>()).add(r);
        }
        List<CostCentreSummary> out = new ArrayList<>();
        by.forEach((k, list) -> out.add(new CostCentreSummary(k, list.size(),
                sum(list, PayRow::gross), sum(list, PayRow::net),
                sum(list, PayRow::gross).add(sum(list, PayRow::employerPf)).add(sum(list, PayRow::employerEsi))
                        .add(sum(list, PayRow::reimbursements)))));
        return out;
    }

    public static Liabilities liabilities(List<PayRow> rows) {
        return new Liabilities(sum(rows, PayRow::pf), sum(rows, PayRow::employerPf), sum(rows, PayRow::esi),
                sum(rows, PayRow::employerEsi), sum(rows, PayRow::professionalTax), sum(rows, PayRow::tds),
                sum(rows, PayRow::gratuityAccrual), sum(rows, PayRow::net));
    }

    public static String glJournal(List<PayRow> rows, String period) {
        StringBuilder sb = new StringBuilder(Csv.row("Period", "CostCentre", "Account", "Debit", "Credit"));
        for (CostCentreSummary c : costCentres(rows)) {
            List<PayRow> list = rows.stream().filter(r -> cc(r).equals(c.costCentre())).toList();
            BigDecimal pf = sum(list, PayRow::pf).add(sum(list, PayRow::employerPf));
            BigDecimal esi = sum(list, PayRow::esi).add(sum(list, PayRow::employerEsi));
            sb.append(Csv.row(period, c.costCentre(), "Salary Expense", c.employerCost(), ""));
            sb.append(Csv.row(period, c.costCentre(), "PF Payable", "", pf));
            sb.append(Csv.row(period, c.costCentre(), "ESI Payable", "", esi));
            sb.append(Csv.row(period, c.costCentre(), "Professional Tax Payable", "", sum(list, PayRow::professionalTax)));
            sb.append(Csv.row(period, c.costCentre(), "TDS Payable", "", sum(list, PayRow::tds)));
            sb.append(Csv.row(period, c.costCentre(), "Employee Loans Recoverable", "", sum(list, PayRow::loan)));
            sb.append(Csv.row(period, c.costCentre(), "Other Recoveries", "", sum(list, PayRow::otherDeductions)));
            sb.append(Csv.row(period, c.costCentre(), "Net Salary Payable", "", sum(list, PayRow::net)));
        }
        return sb.toString();
    }

    private static String cc(PayRow r) {
        return r.costCentre() == null || r.costCentre().isBlank() ? "UNASSIGNED" : r.costCentre();
    }

    private static BigDecimal sum(List<PayRow> rows, java.util.function.Function<PayRow, BigDecimal> f) {
        BigDecimal t = BigDecimal.ZERO.setScale(2);
        for (PayRow r : rows) {
            BigDecimal v = f.apply(r);
            if (v != null) t = t.add(v);
        }
        return t;
    }
}
