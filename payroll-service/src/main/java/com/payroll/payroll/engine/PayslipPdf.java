package com.payroll.payroll.engine;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public final class PayslipPdf {
    private PayslipPdf() {}

    public record Line(String label, BigDecimal amount) {}

    public record View(String company, String period, String employeeCode, String employeeName, String department,
                       String designation, int paidDays, int workingDays, int revision, String status,
                       List<Line> earnings, List<Line> deductions, BigDecimal netPay) {}

    public static byte[] render(View v) {
        List<String> ops = new ArrayList<>();
        text(ops, "F2", 16, 50, 800, v.company());
        text(ops, "F2", 12, 50, 780, "Payslip for " + v.period() + (v.revision() > 1 ? "  (revision " + v.revision() + ")" : ""));
        text(ops, "F1", 10, 50, 760, "Employee: " + v.employeeName() + " (" + v.employeeCode() + ")");
        text(ops, "F1", 10, 50, 746, "Department: " + nz(v.department()) + "    Designation: " + nz(v.designation()));
        text(ops, "F1", 10, 50, 732, "Paid days: " + v.paidDays() + " / " + v.workingDays() + "    Status: " + v.status());
        ops.add("0.5 w 50 722 m 545 722 l S");

        int y = 705;
        text(ops, "F2", 11, 50, y, "Earnings");
        text(ops, "F2", 11, 310, y, "Deductions");
        y -= 16;
        int rows = Math.max(v.earnings().size(), v.deductions().size());
        BigDecimal totalE = BigDecimal.ZERO, totalD = BigDecimal.ZERO;
        for (int i = 0; i < rows; i++) {
            if (i < v.earnings().size()) {
                Line l = v.earnings().get(i);
                text(ops, "F3", 9, 50, y, pad(l.label(), 18) + money(l.amount(), 12));
                totalE = totalE.add(l.amount());
            }
            if (i < v.deductions().size()) {
                Line l = v.deductions().get(i);
                text(ops, "F3", 9, 310, y, pad(l.label(), 18) + money(l.amount(), 12));
                totalD = totalD.add(l.amount());
            }
            y -= 13;
        }
        ops.add("0.5 w 50 " + (y + 6) + " m 545 " + (y + 6) + " l S");
        y -= 8;
        text(ops, "F3", 9, 50, y, pad("Total earnings", 18) + money(totalE, 12));
        text(ops, "F3", 9, 310, y, pad("Total deductions", 18) + money(totalD, 12));
        y -= 26;
        text(ops, "F2", 13, 50, y, "Net pay: INR " + v.netPay().toPlainString());
        text(ops, "F1", 8, 50, 40, "System-generated payslip. Illustrative statutory rules: not a tax document.");
        return build(String.join("\n", ops));
    }

    private static String nz(String s) { return s == null ? "-" : s; }

    private static String pad(String s, int n) {
        String t = s.length() > n ? s.substring(0, n) : s;
        return t + " ".repeat(n - t.length());
    }

    private static String money(BigDecimal a, int width) {
        String s = a.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
        return " ".repeat(Math.max(0, width - s.length())) + s;
    }

    private static void text(List<String> ops, String font, int size, int x, int y, String s) {
        ops.add("BT /" + font + " " + size + " Tf " + x + " " + y + " Td (" + esc(s) + ") Tj ET");
    }

    private static String esc(String s) {
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (c == '(' || c == ')' || c == '\\') sb.append('\\').append(c);
            else if (c < 32 || c > 126) sb.append('?');
            else sb.append(c);
        }
        return sb.toString();
    }

    private static byte[] build(String content) {
        byte[] stream = content.getBytes(StandardCharsets.ISO_8859_1);
        List<String> objs = new ArrayList<>();
        objs.add("<< /Type /Catalog /Pages 2 0 R >>");
        objs.add("<< /Type /Pages /Kids [3 0 R] /Count 1 >>");
        objs.add("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Contents 4 0 R /Resources << /Font << "
                + "/F1 5 0 R /F2 6 0 R /F3 7 0 R >> >> >>");
        objs.add("<< /Length " + stream.length + " >>\nstream\n" + content + "\nendstream");
        objs.add("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>");
        objs.add("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold >>");
        objs.add("<< /Type /Font /Subtype /Type1 /BaseFont /Courier >>");

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        write(out, "%PDF-1.4\n");
        int[] offsets = new int[objs.size()];
        for (int i = 0; i < objs.size(); i++) {
            offsets[i] = out.size();
            write(out, (i + 1) + " 0 obj\n" + objs.get(i) + "\nendobj\n");
        }
        int xref = out.size();
        StringBuilder x = new StringBuilder("xref\n0 " + (objs.size() + 1) + "\n0000000000 65535 f \n");
        for (int o : offsets) {
            x.append(String.format("%010d 00000 n \n", o));
        }
        x.append("trailer\n<< /Size ").append(objs.size() + 1).append(" /Root 1 0 R >>\nstartxref\n").append(xref).append("\n%%EOF\n");
        write(out, x.toString());
        return out.toByteArray();
    }

    private static void write(ByteArrayOutputStream out, String s) {
        byte[] b = s.getBytes(StandardCharsets.ISO_8859_1);
        out.write(b, 0, b.length);
    }
}
