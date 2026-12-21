package com.payroll.payroll.support;

import com.payroll.payroll.ledger.Models.AuditEntry;
import com.payroll.payroll.ledger.Repositories.AuditRepository;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class AuditService {
    private static final Logger log = LoggerFactory.getLogger(AuditService.class);
    private final AuditRepository repository;

    public AuditService(AuditRepository repository) {
        this.repository = repository;
    }

    public void record(String actor, String action, String entityType, String entityId, String detail) {
        try {
            repository.insert(actor, action, entityType, entityId, detail);
        } catch (RuntimeException e) {
            log.warn("audit write failed for {} {}: {}", action, entityId, e.getMessage());
        }
    }

    public void record(String action, String entityType, String entityId, String detail) {
        record(Actor.current(), action, entityType, entityId, detail);
    }

    public List<AuditEntry> recent(String entityId, int limit) {
        return repository.recent(entityId, Math.max(1, Math.min(limit, 500)));
    }
}
