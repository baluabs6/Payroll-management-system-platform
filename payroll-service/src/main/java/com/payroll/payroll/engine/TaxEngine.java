package com.payroll.payroll.engine;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class TaxEngine {
    private TaxEngine() {}

    public record TaxResult(BigDecimal taxableIncome, BigDecimal hraExemption, BigDecimal deductions,
                            BigDecimal taxBeforeCess, BigDecimal surcharge, BigDecimal cess, BigDecimal totalTax) {}

    private static final long[][] NEW_SLABS = {
            {400_000, 0}, {800_000, 5}, {1_200_000, 10}, {1_600_000, 15},
            {2_000_000, 20}, {2_400_000, 25}, {Long.MAX_VALUE, 30}};
    private static final long[][] OLD_SLABS = {
            {250_000, 0}, {500_000, 5}, {1_000_000, 20}, {Long.MAX_VALUE, 30}};

    private static final BigDecimal NEW_STD = BigDecimal.valueOf(75_000);
    private static final BigDecimal OLD_STD = BigDecimal.valueOf(50_000);
    private static final BigDecimal NEW_REBATE_LIMIT = BigDecimal.valueOf(1_200_000);
    private static final BigDecimal OLD_REBATE_LIMIT = BigDecimal.valueOf(500_000);

    public static TaxResult annualTax(TaxRegime regime, BigDecimal annualGross, BigDecimal annualBasic,
                                      BigDecimal annualHra, BigDecimal annualProfTax, Declarations d) {
        if (d == null) {
            d = Declarations.NONE;
        }
        BigDecimal hraExempt = BigDecimal.ZERO;
        BigDecimal deductions = BigDecimal.ZERO;
        BigDecimal taxable;
        BigDecimal slabTax;

        if (regime == TaxRegime.OLD) {
            if (d.annualRentPaid().signum() > 0) {
                BigDecimal rentExcess = d.annualRentPaid().subtract(annualBasic.multiply(new BigDecimal("0.10"))).max(BigDecimal.ZERO);
                BigDecimal cityLimit = annualBasic.multiply(d.metroCity() ? new BigDecimal("0.50") : new BigDecimal("0.40"));
                hraExempt = annualHra.min(rentExcess).min(cityLimit).max(BigDecimal.ZERO);
            }
            deductions = d.section80c().min(BigDecimal.valueOf(150_000))
                    .add(d.section80d().min(BigDecimal.valueOf(50_000)))
                    .add(d.homeLoanInterest().min(BigDecimal.valueOf(200_000)))
                    .add(d.nps80ccd1b().min(BigDecimal.valueOf(50_000)))
                    .add(annualProfTax);
            taxable = annualGross.subtract(OLD_STD).subtract(hraExempt).subtract(deductions).max(BigDecimal.ZERO);
            slabTax = slabs(OLD_SLABS, taxable);
            if (taxable.compareTo(OLD_REBATE_LIMIT) <= 0) {
                slabTax = BigDecimal.ZERO;
            }
        } else {
            taxable = annualGross.subtract(NEW_STD).max(BigDecimal.ZERO);
            slabTax = slabs(NEW_SLABS, taxable);
            if (taxable.compareTo(NEW_REBATE_LIMIT) <= 0) {
                slabTax = BigDecimal.ZERO;
            } else {

                slabTax = slabTax.min(taxable.subtract(NEW_REBATE_LIMIT));
            }
        }

        BigDecimal surcharge = slabTax.multiply(surchargeRate(regime, taxable));
        BigDecimal cess = slabTax.add(surcharge).multiply(new BigDecimal("0.04"));
        BigDecimal total = slabTax.add(surcharge).add(cess);
        return new TaxResult(m(taxable), m(hraExempt), m(deductions), m(slabTax), m(surcharge), m(cess), m(total));
    }

    private static BigDecimal slabs(long[][] slabs, BigDecimal taxable) {
        BigDecimal tax = BigDecimal.ZERO;
        long lower = 0;
        for (long[] slab : slabs) {
            long upper = slab[0];
            BigDecimal portion = taxable.min(BigDecimal.valueOf(upper)).subtract(BigDecimal.valueOf(lower)).max(BigDecimal.ZERO);
            tax = tax.add(portion.multiply(BigDecimal.valueOf(slab[1])).divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP));
            lower = upper;
            if (taxable.compareTo(BigDecimal.valueOf(upper)) <= 0) {
                break;
            }
        }
        return tax;
    }

    private static BigDecimal surchargeRate(TaxRegime regime, BigDecimal taxable) {
        double t = taxable.doubleValue();
        if (t > 50_000_000 && regime == TaxRegime.OLD) return new BigDecimal("0.37");
        if (t > 20_000_000) return new BigDecimal("0.25");
        if (t > 10_000_000) return new BigDecimal("0.15");
        if (t > 5_000_000) return new BigDecimal("0.10");
        return BigDecimal.ZERO;
    }

    private static BigDecimal m(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }
}
