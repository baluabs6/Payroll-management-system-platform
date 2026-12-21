package com.payroll.notification;

import java.math.BigDecimal;
import java.util.function.Consumer;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class NotificationServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(NotificationServiceApplication.class, args);
    }

    public record PayslipEvent(String eventType, String employeeCode, String employeeName, String email,
                               String payPeriod, BigDecimal netPay, int revision, BigDecimal previousNetPay) {}

    @Bean
    Consumer<PayslipEvent> payslipGenerated(NotificationService service) {
        return service::handle;
    }
}
