package com.payroll.employee.crypto;

import java.util.HashMap;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class CryptoConfig {

    @ConfigurationProperties(prefix = "employee.crypto")
    public static class Props {
        private String active = "v1";
        private Map<String, String> keys = new HashMap<>();

        public String getActive() { return active; }
        public void setActive(String active) { this.active = active; }
        public Map<String, String> getKeys() { return keys; }
        public void setKeys(Map<String, String> keys) { this.keys = keys; }
    }

    @Bean
    Props cryptoProps() {
        return new Props();
    }

    @Bean
    FieldCipher fieldCipher(Props props) {
        return new FieldCipher(props.getActive(), props.getKeys());
    }
}
