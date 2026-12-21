package com.payroll.employee.seed;

import com.payroll.employee.Employee;
import com.payroll.employee.EmployeeRepository;
import com.payroll.employee.EmployeeService;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;

@Configuration
@Profile("seed")
public class SqliteSeeder {

    private static final Logger log = LoggerFactory.getLogger(SqliteSeeder.class);

    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    ApplicationRunner seedEmployeesFromSqlite(EmployeeRepository repository, EmployeeService service,
                                              @Value("${seed.sqlite.path:}") String configuredPath) {
        return args -> {
            Path db = locate(configuredPath);
            if (db == null) {
                log.warn("seed profile is on but testdata/dummy-data.db was not found; set seed.sqlite.path. No data loaded.");
                return;
            }
            int created = 0, skipped = 0;
            try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + db.toAbsolutePath());
                 Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery("SELECT * FROM employees ORDER BY employee_code")) {
                while (rs.next()) {
                    String code = rs.getString("employee_code");
                    if (repository.findByEmployeeCode(code).isPresent()) {
                        skipped++;
                        continue;
                    }
                    Employee e = new Employee();
                    e.setEmployeeCode(code);
                    e.setFullName(rs.getString("full_name"));
                    e.setEmail(rs.getString("email"));
                    e.setDepartment(rs.getString("department"));
                    e.setDesignation(rs.getString("designation"));
                    e.setDateOfJoining(date(rs.getString("date_of_joining")));
                    e.setAnnualCtc(new BigDecimal(rs.getString("annual_ctc")));
                    e.setTaxRegime(rs.getString("tax_regime"));
                    e.setState(rs.getString("state"));
                    e.setCostCentre(rs.getString("cost_centre"));
                    e.setSalaryStructure(rs.getString("salary_structure"));
                    e.setBankAccountNumber(rs.getString("bank_account_number"));
                    e.setBankIfsc(rs.getString("bank_ifsc"));
                    service.create(e, "sqlite-seed");
                    String status = rs.getString("status");
                    if (status != null && !"ACTIVE".equals(status)) {
                        service.setStatus(code, status, date(rs.getString("date_of_exit")), "sqlite-seed");
                    }
                    created++;
                }
            }
            log.info("SQLite seed ({}): {} employees created, {} already present", db, created, skipped);
        };
    }

    private static LocalDate date(String s) {
        return s == null || s.isBlank() ? null : LocalDate.parse(s);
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
