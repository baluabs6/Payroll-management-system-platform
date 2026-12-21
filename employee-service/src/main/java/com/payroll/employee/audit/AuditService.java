package com.payroll.employee.audit;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Service;

@Service
public class AuditService {

    public interface AuditRepository extends MongoRepository<AuditEntry, String> {
        List<AuditEntry> findByEmployeeCode(String employeeCode, org.springframework.data.domain.Pageable pageable);
    }

    private static final Logger log = LoggerFactory.getLogger(AuditService.class);
    private final AuditRepository repository;

    public AuditService(AuditRepository repository) {
        this.repository = repository;
    }

    public void record(String actor, String action, String employeeCode, String detail) {
        try {
            AuditEntry e = new AuditEntry();
            e.actor = actor;
            e.action = action;
            e.employeeCode = employeeCode;
            e.detail = detail;
            repository.save(e);
        } catch (RuntimeException ex) {
            log.warn("audit write failed for {} {}: {}", action, employeeCode, ex.getMessage());
        }
    }

    public List<AuditEntry> recent(String employeeCode, int limit) {
        var page = PageRequest.of(0, Math.max(1, Math.min(limit, 500)), Sort.by(Sort.Direction.DESC, "at"));
        if (employeeCode == null || employeeCode.isBlank()) {
            return repository.findAll(page).getContent();
        }
        return repository.findByEmployeeCode(employeeCode, page);
    }
}
