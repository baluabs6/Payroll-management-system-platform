package com.payroll.payroll.engine;

import java.math.BigDecimal;

public record Declarations(BigDecimal section80c, BigDecimal section80d, BigDecimal homeLoanInterest,
                           BigDecimal nps80ccd1b, BigDecimal annualRentPaid, boolean metroCity,
                           BigDecimal previousEmployerIncome, BigDecimal previousEmployerTds) {

    public Declarations(BigDecimal section80c, BigDecimal section80d, BigDecimal homeLoanInterest,
                        BigDecimal nps80ccd1b, BigDecimal annualRentPaid, boolean metroCity) {
        this(section80c, section80d, homeLoanInterest, nps80ccd1b, annualRentPaid, metroCity, null, null);
    }

    public static final Declarations NONE =
            new Declarations(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, false);

    public Declarations {
        section80c = nz(section80c);
        section80d = nz(section80d);
        homeLoanInterest = nz(homeLoanInterest);
        nps80ccd1b = nz(nps80ccd1b);
        annualRentPaid = nz(annualRentPaid);
        previousEmployerIncome = nz(previousEmployerIncome);
        previousEmployerTds = nz(previousEmployerTds);
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null || v.signum() < 0 ? BigDecimal.ZERO : v;
    }
}
