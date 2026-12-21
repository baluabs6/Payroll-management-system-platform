package com.payroll.ai;

import java.math.BigDecimal;
import java.util.List;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

@FeignClient(name = "payroll-service", url = "${clients.payroll-service.url:http://localhost:8082}")
public interface PayrollClient {

    @GetMapping("/api/payroll/payslips/{employeeCode}")
    List<PayslipData> history(@PathVariable("employeeCode") String employeeCode);

    @PostMapping("/api/payroll/tax/simulate")
    SimResult simulate(@RequestBody SimRequest request);

    @GetMapping("/api/payroll/periods/{period}/variance")
    List<VarianceFlag> variance(@PathVariable("period") String period, @RequestParam("threshold") BigDecimal threshold);

    record SimRequest(BigDecimal annualCtc, String state, String structure) {}

    record RegimeOutput(BigDecimal grossPay, BigDecimal incomeTax, BigDecimal providentFund, BigDecimal professionalTax,
                        BigDecimal netPay, BigDecimal projectedAnnualTax) {}

    record SimResult(RegimeOutput newRegime, RegimeOutput oldRegime, String recommended, BigDecimal annualTaxSaving) {}

    record VarianceFlag(String employeeCode, String reason, BigDecimal previousNet, BigDecimal currentNet, BigDecimal changePct) {}
}
