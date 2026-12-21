package com.payroll.payroll.engine;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

public final class BankFileGenerator {
    private BankFileGenerator() {}

    public record Instruction(String employeeCode, String name, String accountNumber, String ifsc,
                              BigDecimal amount, String reference) {}

    public record BankFile(String csv, int count, BigDecimal total, List<String> missingBankDetails) {}

    public static BankFile neft(List<Instruction> items, String debitAccount, String narration) {
        StringBuilder sb = new StringBuilder(Csv.row("PaymentType", "BeneficiaryName", "BeneficiaryAccount", "IFSC",
                "Amount", "DebitAccount", "Reference", "Narration"));
        List<String> missing = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        int count = 0;
        for (Instruction i : items) {
            if (i.accountNumber() == null || i.accountNumber().isBlank() || i.ifsc() == null || i.ifsc().isBlank()) {
                missing.add(i.employeeCode());
                continue;
            }
            if (i.amount().signum() <= 0) {
                continue;
            }
            sb.append(Csv.row("NEFT", i.name(), i.accountNumber(), i.ifsc(), i.amount().toPlainString(), debitAccount,
                    i.reference(), narration));
            total = total.add(i.amount());
            count++;
        }
        return new BankFile(sb.toString(), count, total, missing);
    }

    public static String mask(String account) {
        if (account == null || account.length() <= 4) {
            return "****";
        }
        return "*".repeat(account.length() - 4) + account.substring(account.length() - 4);
    }
}
