package com.payroll.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class AssistantLogicTest {

    private static BigDecimal bd(String v) { return new BigDecimal(v); }

    private static PayslipData slip(String period, String gross, String pf, String tax, String net) {
        return new PayslipData(period, bd("40000"), bd("20000"), null, bd("40000"), null, null, null, null, null,
                bd(gross), bd(pf), null, bd("200"), bd(tax), null, null, null, bd("0"), bd(net), 30, 30, "NEW", 1);
    }

    @Test
    void explainsBreakdownAndComparesWithPreviousMonth() {
        var cur = slip("2026-12", "100000", "1800", "5000", "93000");
        var prev = slip("2026-11", "100000", "1800", "0", "98000");
        String text = RulesExplainer.explain("Why is my take home lower this month?", List.of(cur, prev));
        assertTrue(text.contains("fell by INR 5000.00"), text);
        assertTrue(text.contains("income tax removed INR 5000.00"), text);
        assertTrue(text.contains("Net pay is INR 93000.00"), text);
    }

    @Test
    void noPayslipsGivesAFriendlyAnswer() {
        assertTrue(RulesExplainer.explain("hi", List.of()).contains("could not find"));
    }

    @Test
    void policySearchFindsTheRightSection() {
        var s = new PolicySearch();
        s.addDocument("p.md", "# Reimbursements\nSubmit claims in the portal.\n\n# Provident fund\nPF is 12 percent of basic.");
        var hits = s.search("How much provident fund is deducted?", 2);
        assertEquals("Provident fund", hits.get(0).chunk().heading());
        assertTrue(s.search("xyzzy", 2).isEmpty());
    }
}
