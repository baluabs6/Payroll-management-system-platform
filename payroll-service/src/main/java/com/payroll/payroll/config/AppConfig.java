package com.payroll.payroll.config;

import com.payroll.payroll.ledger.Repositories.RunRepository;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
public class AppConfig {

    private static final Logger log = LoggerFactory.getLogger(AppConfig.class);

    @Bean(destroyMethod = "shutdown")
    ExecutorService payrollExecutor() {
        return Executors.newFixedThreadPool(2);
    }

    @Bean
    ApplicationRunner failStaleRuns(RunRepository runs) {
        return args -> {
            int n = runs.failStale();
            if (n > 0) {
                log.warn("marked {} stale payroll run(s) as FAILED", n);
            }
        };
    }
}
