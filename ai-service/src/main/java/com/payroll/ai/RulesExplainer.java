package com.payroll.ai;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class RulesExplainer {
    private RulesExplainer() {}

    public static String explain(String question, List<PayslipData> newestFirst) {
        if (newestFirst == null || newestFirst.isEmpty()) {
            return "I could not find any payslips for this employee yet.";
        }
        PayslipData cur = newestFirst.get(0);
        PayslipData prev = newestFirst.size() > 1 ? newestFirst.get(1) : null;
        String q = question == null ? "" : question.toLowerCase();

        StringBuilder sb = new StringBuilder();
        boolean compare = prev != null && (q.contains("why") || q.contains("change") || q.contains("differ")
                || q.contains("lower") || q.contains("higher") || q.contains("less") || q.contains("more")
                || q.contains("compare") || q.contains("last month") || q.contains("previous"));
        if (compare) {
            sb.append(compareText(cur, prev));
            sb.append("\n\n");
        }
        if (q.contains("tax") || q.contains("tds")) {
            sb.append("Income tax (TDS) for ").append(cur.payPeriod()).append(" is ").append(money(cur.incomeTax()))
                    .append(". It is your projected tax for the financial year, minus what was already deducted, spread over the months that remain, so it changes when your income or declarations change.");
            if (cur.taxRegime() != null) {
                sb.append(" Your regime is ").append(cur.taxRegime()).append(".");
            }
            sb.append("\n\n");
        }
        sb.append(breakdown(cur));
        sb.append("\n\n(This is a calculated summary of your payslip, not tax advice.)");
        return sb.toString().trim();
    }

    static String breakdown(PayslipData p) {
        StringBuilder sb = new StringBuilder("Payslip for ").append(p.payPeriod());
        if (p.revision() > 1) sb.append(" (revision ").append(p.revision()).append(")");
        sb.append(": gross pay ").append(money(p.grossPay())).append(" (");
        sb.append(join(earnings(p))).append("). ");
        sb.append("Deductions total ").append(money(p.totalDeductions())).append(" (").append(join(deductions(p))).append("). ");
        sb.append("Net pay is ").append(money(p.netPay())).append(".");
        if (p.workingDays() > 0 && p.paidDays() < p.workingDays()) {
            sb.append(" You were paid for ").append(p.paidDays()).append(" of ").append(p.workingDays()).append(" days, so salary components are prorated.");
        }
        if (gt(p.reimbursements())) {
            sb.append(" Reimbursements of ").append(money(p.reimbursements())).append(" are added to your net pay and are not taxed.");
        }
        return sb.toString();
    }

    static String compareText(PayslipData cur, PayslipData prev) {
        BigDecimal diff = nz(cur.netPay()).subtract(nz(prev.netPay()));
        StringBuilder sb = new StringBuilder("Compared with ").append(prev.payPeriod()).append(", your net pay ");
        if (diff.signum() == 0) {
            return sb.append("is unchanged at ").append(money(cur.netPay())).append(".").toString();
        }
        sb.append(diff.signum() > 0 ? "rose" : "fell").append(" by ").append(money(diff.abs())).append(" (")
                .append(money(prev.netPay())).append(" to ").append(money(cur.netPay())).append("). Main reasons: ");
        Map<String, BigDecimal> changes = new LinkedHashMap<>();
        changes.put("gross pay", nz(cur.grossPay()).subtract(nz(prev.grossPay())));
        changes.put("provident fund", nz(cur.providentFund()).subtract(nz(prev.providentFund())).negate());
        changes.put("professional tax", nz(cur.professionalTax()).subtract(nz(prev.professionalTax())).negate());
        changes.put("income tax", nz(cur.incomeTax()).subtract(nz(prev.incomeTax())).negate());
        changes.put("loan or advance recovery", nz(cur.loanDeduction()).subtract(nz(prev.loanDeduction())).negate());
        changes.put("other recoveries", nz(cur.recoveries()).add(nz(cur.noticeRecovery())).subtract(nz(prev.recoveries())).subtract(nz(prev.noticeRecovery())).negate());
        changes.put("reimbursements", nz(cur.reimbursements()).subtract(nz(prev.reimbursements())));
        List<String> parts = new ArrayList<>();
        changes.entrySet().stream().filter(e -> e.getValue().signum() != 0)
                .sorted((a, b) -> b.getValue().abs().compareTo(a.getValue().abs())).limit(3)
                .forEach(e -> parts.add(e.getKey() + " " + (e.getValue().signum() > 0 ? "added " : "removed ") + money(e.getValue().abs())));
        sb.append(parts.isEmpty() ? "no single component changed much" : String.join("; ", parts)).append(".");
        return sb.toString();
    }

    private static List<String> earnings(PayslipData p) {
        List<String> l = new ArrayList<>();
        add(l, "basic", p.basic());
        add(l, "HRA", p.hra());
        add(l, "conveyance", p.conveyance());
        add(l, "special allowance", p.specialAllowance());
        add(l, "overtime", p.overtimePay());
        add(l, "bonus", p.bonus());
        add(l, "arrears", p.arrears());
        add(l, "leave encashment", p.leaveEncashment());
        return l;
    }

    private static List<String> deductions(PayslipData p) {
        List<String> l = new ArrayList<>();
        add(l, "provident fund", p.providentFund());
        add(l, "ESI", p.esi());
        add(l, "professional tax", p.professionalTax());
        add(l, "income tax", p.incomeTax());
        add(l, "loan or advance", p.loanDeduction());
        add(l, "recoveries", p.recoveries());
        add(l, "notice recovery", p.noticeRecovery());
        return l;
    }

    private static void add(List<String> l, String label, BigDecimal v) {
        if (gt(v)) l.add(label + " " + money(v));
    }

    private static String join(List<String> l) {
        return l.isEmpty() ? "none" : String.join(", ", l);
    }

    private static boolean gt(BigDecimal v) {
        return v != null && v.signum() > 0;
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    static String money(BigDecimal v) {
        return "INR " + (v == null ? "0.00" : v.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString());
    }
}
