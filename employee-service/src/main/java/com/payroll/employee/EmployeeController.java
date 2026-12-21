package com.payroll.employee;

import com.payroll.employee.EmployeeService.BankDetail;
import com.payroll.employee.EmployeeService.Benchmark;
import com.payroll.employee.EmployeeService.ChangeInput;
import com.payroll.employee.EmployeeService.ImportResult;
import com.payroll.employee.audit.AuditEntry;
import com.payroll.employee.audit.AuditService;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/employees")
public class EmployeeController {

    private static final String READERS = "hasAnyRole('HR_ADMIN','PAYROLL_ADMIN')";
    private static final String HR = "hasRole('HR_ADMIN')";

    private final EmployeeService service;
    private final EmployeeRepository repository;
    private final AuditService audit;

    public EmployeeController(EmployeeService service, EmployeeRepository repository, AuditService audit) {
        this.service = service;
        this.repository = repository;
        this.audit = audit;
    }

    public record StatusRequest(String status, LocalDate dateOfExit) {}
    public record Decision(boolean approve, String note) {}
    public record Profile(String employeeCode, String fullName, String department, String designation,
                          LocalDate dateOfJoining, String taxRegime, String state, String status) {}

    @GetMapping
    @PreAuthorize(READERS)
    public List<Employee> list(@RequestParam(defaultValue = "true") boolean activeOnly) {
        return activeOnly ? repository.findByActiveTrue() : repository.findAll();
    }

    @GetMapping("/search")
    @PreAuthorize(READERS)
    public PageResponse<Employee> search(@RequestParam(required = false) String q,
                                         @RequestParam(required = false) String department,
                                         @RequestParam(defaultValue = "ALL") String status,
                                         @RequestParam(defaultValue = "0") int page,
                                         @RequestParam(defaultValue = "25") int size) {
        return service.search(q, department, status, page, size);
    }

    @GetMapping("/me")
    public ResponseEntity<Profile> me(Authentication auth) {
        String code = Actor.employeeCode(auth);
        if (code == null) {
            return ResponseEntity.notFound().build();
        }
        return repository.findByEmployeeCode(code)
                .map(e -> ResponseEntity.ok(new Profile(e.getEmployeeCode(), e.getFullName(), e.getDepartment(),
                        e.getDesignation(), e.getDateOfJoining(), e.getTaxRegime(), e.getState(), e.getStatus())))
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/{employeeCode}")
    @PreAuthorize(READERS)
    public Employee get(@PathVariable String employeeCode) {
        return service.get(employeeCode);
    }

    @GetMapping("/export")
    @PreAuthorize(READERS)
    public ResponseEntity<String> export() {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"employees.csv\"")
                .contentType(MediaType.parseMediaType("text/csv")).body(service.exportCsv());
    }

    @GetMapping("/bank-details")
    @PreAuthorize("hasRole('PAYROLL_ADMIN')")
    public List<BankDetail> bankDetails() {
        return service.bankDetails(Actor.current());
    }

    @GetMapping("/benchmarks")
    @PreAuthorize(HR)
    public List<Benchmark> benchmarks(@RequestParam(defaultValue = "5") int minCohort) {
        return service.benchmarks(minCohort);
    }

    @GetMapping("/audit")
    @PreAuthorize(READERS)
    public List<AuditEntry> audit(@RequestParam(required = false) String employeeCode, @RequestParam(defaultValue = "100") int limit) {
        return audit.recent(employeeCode, limit);
    }

    @PostMapping
    @PreAuthorize(HR)
    @ResponseStatus(HttpStatus.CREATED)
    public Employee create(@Valid @RequestBody Employee employee) {
        return service.create(employee, Actor.current());
    }

    @PutMapping("/{employeeCode}")
    @PreAuthorize(HR)
    public Employee update(@PathVariable String employeeCode, @Valid @RequestBody EmployeeUpdate body) {
        return service.update(employeeCode, body, Actor.current());
    }

    @DeleteMapping("/{employeeCode}")
    @PreAuthorize(HR)
    public ResponseEntity<Void> deactivate(@PathVariable String employeeCode) {
        service.setStatus(employeeCode, "EXITED", null, Actor.current());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{employeeCode}/reactivate")
    @PreAuthorize(HR)
    public Employee reactivate(@PathVariable String employeeCode) {
        return service.setStatus(employeeCode, "ACTIVE", null, Actor.current());
    }

    @PostMapping("/{employeeCode}/status")
    @PreAuthorize(HR)
    public Employee status(@PathVariable String employeeCode, @RequestBody StatusRequest body) {
        return service.setStatus(employeeCode, body.status(), body.dateOfExit(), Actor.current());
    }

    @PostMapping(value = "/import", consumes = {"text/csv", "text/plain"})
    @PreAuthorize(HR)
    public ImportResult importCsv(@RequestBody String csv) {
        return service.importCsv(csv, Actor.current());
    }

    @PostMapping("/{employeeCode}/change-requests")
    @PreAuthorize(HR)
    @ResponseStatus(HttpStatus.CREATED)
    public ChangeRequest requestChange(@PathVariable String employeeCode, @RequestBody ChangeInput body) {
        return service.requestChange(employeeCode, body, Actor.current());
    }

    @GetMapping("/change-requests")
    @PreAuthorize(HR)
    public List<ChangeRequest> changeRequests(@RequestParam(required = false) String status) {
        return service.changeRequests(status);
    }

    @PostMapping("/change-requests/{id}/decision")
    @PreAuthorize(HR)
    public ChangeRequest decide(@PathVariable String id, @RequestBody Decision body) {
        return service.decide(id, body.approve(), body.note(), Actor.current());
    }

    @GetMapping("/{employeeCode}/personal-data")
    @PreAuthorize(HR)
    public Map<String, Object> personalData(@PathVariable String employeeCode) {
        return service.exportPersonalData(employeeCode, Actor.current());
    }

    @PostMapping("/{employeeCode}/anonymise")
    @PreAuthorize(HR)
    public Employee anonymise(@PathVariable String employeeCode) {
        return service.anonymise(employeeCode, Actor.current());
    }

    @PostMapping("/crypto/rotate")
    @PreAuthorize(HR)
    public Map<String, Integer> rotate() {
        return Map.of("reEncrypted", service.rotateKeys(Actor.current()));
    }
}
