package com.payroll.payroll.engine;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class VarianceAnalyzer {
    private VarianceAnalyzer() {}

    public record Row(String employeeCode, String employeeName, BigDecimal gross, BigDecimal net, BigDecimal tds) {}

    public record Flag(String employeeCode, String employeeName, String reason, BigDecimal previousNet,
                       BigDecimal currentNet, BigDecimal changePct) {}

    public static List<Flag> analyse(List<Row> current, List<Row> previous, BigDecimal thresholdPct) {
        Map<String, Row> prev = new HashMap<>();
        previous.forEach(r -> prev.put(r.employeeCode(), r));
        Map<String, Row> curr = new HashMap<>();
        current.forEach(r -> curr.put(r.employeeCode(), r));
        List<Flag> flags = new ArrayList<>();

        for (Row c : current) {
            Row p = prev.get(c.employeeCode());
            if (p == null) {
                flags.add(new Flag(c.employeeCode(), c.employeeName(), "NEW_IN_PERIOD", null, c.net(), null));
                continue;
            }
            BigDecimal pct = pct(p.net(), c.net());
            if (pct.abs().compareTo(thresholdPct) > 0) {
                flags.add(new Flag(c.employeeCode(), c.employeeName(), pct.signum() > 0 ? "NET_PAY_UP" : "NET_PAY_DOWN",
                        p.net(), c.net(), pct));
            }
            BigDecimal tdsPct = pct(p.tds(), c.tds());
            if (p.tds().signum() > 0 && tdsPct.abs().compareTo(thresholdPct.multiply(BigDecimal.valueOf(2))) > 0) {
                flags.add(new Flag(c.employeeCode(), c.employeeName(), "TDS_CHANGE", p.net(), c.net(), tdsPct));
            }
        }
        for (Row p : previous) {
            if (!curr.containsKey(p.employeeCode())) {
                flags.add(new Flag(p.employeeCode(), p.employeeName(), "MISSING_IN_PERIOD", p.net(), null, null));
            }
        }
        return flags;
    }

    private static BigDecimal pct(BigDecimal from, BigDecimal to) {
        if (from == null || from.signum() == 0) {
            return to != null && to.signum() != 0 ? BigDecimal.valueOf(100) : BigDecimal.ZERO;
        }
        return to.subtract(from).multiply(BigDecimal.valueOf(100)).divide(from, 2, RoundingMode.HALF_UP);
    }
}
