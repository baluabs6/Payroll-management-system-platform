package com.payroll.ai;

import java.math.BigDecimal;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

@Component
public class SimulationTools {

    private final PayrollClient payroll;

    public SimulationTools(PayrollClient payroll) {
        this.payroll = payroll;
    }

    @Tool(description = "Calculate monthly take-home pay and the yearly tax under both the old and the new Indian tax regime "
            + "for a given annual CTC in rupees. Use this for what-if questions about salary changes or regime choice.")
    public String simulateTakeHome(@ToolParam(description = "Annual cost to company in rupees") BigDecimal annualCtc,
                                   @ToolParam(description = "State code for professional tax, for example TS, KA or MH; empty if unknown", required = false) String state) {
        var r = payroll.simulate(new PayrollClient.SimRequest(annualCtc, state, null));
        return "New regime: net pay per month " + r.newRegime().netPay() + ", annual tax " + r.newRegime().projectedAnnualTax()
                + ". Old regime (no declarations): net pay per month " + r.oldRegime().netPay() + ", annual tax "
                + r.oldRegime().projectedAnnualTax() + ". Lower tax: " + r.recommended() + " regime, saving "
                + r.annualTaxSaving() + " per year. Declarations such as 80C can lower the old-regime tax further.";
    }
}
