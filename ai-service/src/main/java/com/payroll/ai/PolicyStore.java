package com.payroll.ai;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

@Component
public class PolicyStore {

    private static final Logger log = LoggerFactory.getLogger(PolicyStore.class);
    private final PolicySearch search = new PolicySearch();

    public PolicyStore(@Value("${payroll.ai.policy-location:classpath:policies/}") String location) {
        try {
            String base = location.endsWith("/") ? location : location + "/";
            for (Resource r : new PathMatchingResourcePatternResolver().getResources(base + "*.md")) {
                try (InputStream in = r.getInputStream()) {
                    search.addDocument(r.getFilename(), new String(in.readAllBytes(), StandardCharsets.UTF_8));
                }
            }
            log.info("loaded {} policy sections from {}", search.size(), location);
        } catch (IOException e) {
            log.warn("no policy documents loaded from {}: {}", location, e.getMessage());
        }
    }

    public PolicySearch search() {
        return search;
    }
}
