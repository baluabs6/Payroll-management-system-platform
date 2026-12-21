package com.payroll.employee;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

@Configuration
@Profile("dev")
public class DevSupport {

    @Bean
    JwtDecoder devJwtDecoder(@Value("${dev.jwt-secret}") String secret) {
        return NimbusJwtDecoder.withSecretKey(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256")).build();
    }

    @Bean
    ApplicationRunner seedDemoEmployees(EmployeeRepository repository, EmployeeService service) {
        return args -> {
            if (repository.count() > 0) {
                return;
            }
            Object[][] demo = {
                    {"E1001", "Asha Rao", "Engineering", "Software Engineer", 1800000, "TS", "CC-ENG", "NEW", "DEFAULT"},
                    {"E1002", "Vikram Shah", "Engineering", "Software Engineer", 2200000, "KA", "CC-ENG", "OLD", "DEFAULT"},
                    {"E1003", "Meera Nair", "Engineering", "Software Engineer", 1500000, "TS", "CC-ENG", "NEW", "DEFAULT"},
                    {"E1004", "Rohan Iyer", "Engineering", "Tech Lead", 3600000, "MH", "CC-ENG", "NEW", "EXECUTIVE"},
                    {"E1005", "Sana Khan", "Finance", "Accountant", 960000, "TS", "CC-FIN", "NEW", "DEFAULT"},
                    {"E1006", "Karthik Reddy", "Finance", "Accountant", 1020000, "KA", "CC-FIN", "OLD", "DEFAULT"},
                    {"E1007", "Divya Menon", "Finance", "Accountant", 1080000, "TS", "CC-FIN", "NEW", "DEFAULT"},
                    {"E1008", "Imran Ali", "Operations", "Associate", 216000, "TS", "CC-OPS", "NEW", "DEFAULT"},
                    {"E1009", "Neha Gupta", "Operations", "Associate", 420000, "MH", "CC-OPS", "NEW", "DEFAULT"},
                    {"E1010", "Arjun Das", "Operations", "Consultant", 2400000, "TS", "CC-OPS", "NEW", "CONSULTANT"},
            };
            int i = 0;
            for (Object[] d : demo) {
                Employee e = new Employee();
                e.setEmployeeCode((String) d[0]);
                e.setFullName((String) d[1]);
                e.setEmail(((String) d[1]).toLowerCase().replace(' ', '.') + "@example.com");
                e.setDepartment((String) d[2]);
                e.setDesignation((String) d[3]);
                e.setAnnualCtc(BigDecimal.valueOf((Integer) d[4]));
                e.setState((String) d[5]);
                e.setCostCentre((String) d[6]);
                e.setTaxRegime((String) d[7]);
                e.setSalaryStructure((String) d[8]);
                e.setDateOfJoining(LocalDate.now().minusYears(2).withDayOfMonth(1));
                e.setBankAccountNumber("5010" + String.format("%08d", 1000 + (++i) * 111));
                e.setBankIfsc("HDFC0001234");
                service.create(e, "dev-seed");
            }
        };
    }
}
