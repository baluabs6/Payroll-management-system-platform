package com.payroll.payroll.seed;

import com.payroll.payroll.engine.LoanCalculator;
import com.payroll.payroll.ledger.Repositories.AdjustmentRepository;
import com.payroll.payroll.ledger.Repositories.AttendanceRepository;
import com.payroll.payroll.ledger.Repositories.DeclarationRepository;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration
@Profile("seed")
public class SqliteSeeder {

    private static final Logger log = LoggerFactory.getLogger(SqliteSeeder.class);
    private static final String ACTOR = "sqlite-seed";

    @Bean
    ApplicationRunner seedLedgerFromSqlite(AdjustmentRepository ledger, AttendanceRepository attendance,
                                           DeclarationRepository declarations,
                                           @Value("${seed.sqlite.path:}") String configuredPath) {
        return args -> {
            Path db = locate(configuredPath);
            if (db == null) {
                log.warn("seed profile is on but testdata/dummy-data.db was not found; set seed.sqlite.path. No data loaded.");
                return;
            }
            if (!ledger.listAdjustments(null, null).isEmpty() || !ledger.listLoans(null, null).isEmpty()) {
                log.info("SQLite seed skipped: payroll tables already contain data");
                return;
            }
            int att = 0, loans = 0, adj = 0, leave = 0, decl = 0;
            try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + db.toAbsolutePath()); Statement st = c.createStatement()) {
                try (ResultSet rs = st.executeQuery("SELECT * FROM attendance")) {
                    while (rs.next()) {
                        attendance.upsert(rs.getString("employee_code"), rs.getString("pay_period"),
                                rs.getInt("lop_days"), dec(rs, "overtime_hours"));
                        att++;
                    }
                }
                try (ResultSet rs = st.executeQuery("SELECT * FROM loans")) {
                    while (rs.next()) {
                        String kind = rs.getString("kind");
                        BigDecimal principal = dec(rs, "principal");
                        BigDecimal rate = "ADVANCE".equals(kind) ? BigDecimal.ZERO : dec(rs, "annual_rate");
                        int months = rs.getInt("tenure_months");
                        BigDecimal emi = LoanCalculator.emi(principal, rate, months);
                        UUID id = ledger.insertLoan(rs.getString("employee_code"), kind, principal, rate, months, emi,
                                emi.multiply(BigDecimal.valueOf(months)), ACTOR);
                        if ("ACTIVE".equals(rs.getString("status"))) {
                            ledger.decideLoan(id, "ACTIVE", ACTOR);
                        }
                        loans++;
                    }
                }
                try (ResultSet rs = st.executeQuery("SELECT * FROM adjustments")) {
                    while (rs.next()) {
                        UUID id = ledger.insertAdjustment(rs.getString("employee_code"), rs.getString("kind"),
                                dec(rs, "amount"), rs.getString("description"), rs.getString("pay_period"), ACTOR);
                        if ("APPROVED".equals(rs.getString("status"))) {
                            ledger.decideAdjustment(id, "APPROVED", ACTOR);
                        }
                        adj++;
                    }
                }
                try (ResultSet rs = st.executeQuery("SELECT * FROM leave_requests")) {
                    while (rs.next()) {
                        UUID id = attendance.insertLeave(rs.getString("employee_code"), rs.getString("leave_type"),
                                LocalDate.parse(rs.getString("from_date")), LocalDate.parse(rs.getString("to_date")),
                                rs.getInt("days"), rs.getString("reason"));
                        if ("APPROVED".equals(rs.getString("status"))) {
                            attendance.decideLeave(id, "APPROVED", ACTOR);
                        }
                        leave++;
                    }
                }
                try (ResultSet rs = st.executeQuery("SELECT * FROM tax_declarations")) {
                    while (rs.next()) {
                        declarations.upsert(rs.getString("employee_code"), rs.getString("fiscal_year"),
                                dec(rs, "section_80c"), dec(rs, "section_80d"), dec(rs, "home_loan_interest"),
                                dec(rs, "nps_80ccd1b"), dec(rs, "annual_rent_paid"), rs.getInt("metro_city") != 0,
                                dec(rs, "previous_employer_income"), dec(rs, "previous_employer_tds"));
                        decl++;
                    }
                }
            }
            log.info("SQLite seed ({}): {} attendance, {} loans, {} adjustments, {} leave, {} declarations",
                    db, att, loans, adj, leave, decl);
        };
    }

    private static BigDecimal dec(ResultSet rs, String column) throws java.sql.SQLException {
        String s = rs.getString(column);
        return s == null ? BigDecimal.ZERO : new BigDecimal(s);
    }

    static Path locate(String configured) {
        if (configured != null && !configured.isBlank()) {
            Path p = Path.of(configured);
            return Files.isRegularFile(p) ? p : null;
        }
        Path dir = Path.of("").toAbsolutePath();
        for (int i = 0; i < 4 && dir != null; i++, dir = dir.getParent()) {
            Path p = dir.resolve("testdata").resolve("dummy-data.db");
            if (Files.isRegularFile(p)) {
                return p;
            }
        }
        return null;
    }
}
