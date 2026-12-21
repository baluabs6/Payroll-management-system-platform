package com.payroll.payroll.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.payroll.payroll.ledger.Models.OutboxRow;
import com.payroll.payroll.ledger.Repositories.OutboxRepository;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cloud.stream.function.StreamBridge;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@ConditionalOnProperty(name = "payroll.outbox.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final String BINDING = "payslipGenerated-out-0";

    private final OutboxRepository outbox;
    private final StreamBridge streamBridge;
    private final TransactionTemplate tx;
    private final ObjectMapper mapper;

    public OutboxRelay(OutboxRepository outbox, StreamBridge streamBridge, TransactionTemplate tx, ObjectMapper mapper) {
        this.outbox = outbox;
        this.streamBridge = streamBridge;
        this.tx = tx;
        this.mapper = mapper;
    }

    @Scheduled(fixedDelayString = "${payroll.outbox.poll-ms:2000}")
    public void flush() {
        try {
            tx.executeWithoutResult(st -> {
                for (OutboxRow row : outbox.claim(100)) {
                    Map<?, ?> payload;
                    try {
                        payload = mapper.readValue(row.payload(), Map.class);
                    } catch (JsonProcessingException e) {
                        throw new IllegalStateException("unreadable outbox payload " + row.id(), e);
                    }
                    if (!streamBridge.send(BINDING, payload)) {
                        throw new IllegalStateException("broker refused event " + row.id());
                    }
                    outbox.markSent(row.id());
                }
            });
        } catch (RuntimeException e) {
            log.warn("outbox relay will retry: {}", e.getMessage());
        }
    }

    @Scheduled(cron = "0 30 2 * * *")
    public void purge() {
        int n = outbox.purgeSent(14);
        if (n > 0) {
            log.info("purged {} delivered outbox events", n);
        }
    }
}
