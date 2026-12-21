package com.payroll.employee;

import com.payroll.employee.Employee.SalaryRevision;
import com.payroll.employee.audit.AuditService;
import com.payroll.employee.crypto.FieldCipher;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

@Service
public class EmployeeService {

    public record ChangeInput(String type, LocalDate effectiveFrom, BigDecimal annualCtc, String bankAccountNumber,
                              String bankIfsc, String note) {}

    public record BankDetail(String employeeCode, String accountNumber, String ifsc, Instant bankUpdatedAt) {}

    public record ImportResult(int created, int updated, List<String> errors) {}

    public record Benchmark(String designation, int headcount, BigDecimal min, BigDecimal median, BigDecimal max) {}

    private final EmployeeRepository repository;
    private final ChangeRequestRepository changes;
    private final ObjectProvider<MongoTemplate> mongo;
    private final FieldCipher cipher;
    private final AuditService audit;
    private final boolean makerChecker;

    public EmployeeService(EmployeeRepository repository, ChangeRequestRepository changes, ObjectProvider<MongoTemplate> mongo,
                           FieldCipher cipher, AuditService audit,
                           @Value("${employee.maker-checker:true}") boolean makerChecker) {
        this.repository = repository;
        this.changes = changes;
        this.mongo = mongo;
        this.cipher = cipher;
        this.audit = audit;
        this.makerChecker = makerChecker;
    }

    public Employee get(String code) {
        return repository.findByEmployeeCode(code).orElseThrow(() -> new Exceptions.NotFound("employee not found: " + code));
    }

    public Employee create(Employee e, String actor) {
        e.setId(null);
        e.setStatus(e.getStatus() == null ? "ACTIVE" : e.getStatus());
        e.setSalaryHistory(new ArrayList<>(List.of(new SalaryRevision(
                e.getDateOfJoining() != null ? e.getDateOfJoining() : LocalDate.now(), e.getAnnualCtc(), actor))));
        storeBank(e, e.getBankAccountNumber());
        Employee saved = repository.save(e);
        audit.record(actor, "EMPLOYEE_CREATED", saved.getEmployeeCode(), "department " + saved.getDepartment());
        return saved;
    }

    public Employee update(String code, EmployeeUpdate body, String actor) {
        Employee e = get(code);
        boolean ctcChanged = e.getAnnualCtc() == null || body.annualCtc().compareTo(e.getAnnualCtc()) != 0;
        boolean bankGiven = body.bankAccountNumber() != null && !body.bankAccountNumber().isBlank();
        if (makerChecker && (ctcChanged || bankGiven)) {
            throw new Exceptions.Conflict("maker-checker is on: submit CTC and bank changes as a change request "
                    + "(POST /api/employees/" + code + "/change-requests)");
        }
        body.applyTo(e);
        if (body.bankIfsc() != null && !bankGiven) {
            e.setBankIfsc(body.bankIfsc());
        }
        if (ctcChanged) {
            applyCtc(e, LocalDate.now(), body.annualCtc(), actor);
            audit.record(actor, "CTC_CHANGED", code, "effective " + LocalDate.now());
        }
        if (bankGiven) {
            storeBank(e, body.bankAccountNumber());
            if (body.bankIfsc() != null) e.setBankIfsc(body.bankIfsc());
            audit.record(actor, "BANK_CHANGED", code, "account ending " + e.getBankAccountLast4());
        }
        Employee saved = repository.save(e);
        audit.record(actor, "EMPLOYEE_UPDATED", code, null);
        return saved;
    }

    public Employee setStatus(String code, String status, LocalDate exitDate, String actor) {
        if (!List.of("ACTIVE", "ON_NOTICE", "EXITED").contains(status)) {
            throw new IllegalArgumentException("status must be ACTIVE, ON_NOTICE or EXITED");
        }
        Employee e = get(code);
        e.setStatus(status);
        if ("ACTIVE".equals(status)) {
            e.setDateOfExit(null);
        } else if (exitDate != null) {
            e.setDateOfExit(exitDate);
        } else if (e.getDateOfExit() == null && "EXITED".equals(status)) {
            e.setDateOfExit(LocalDate.now());
        }
        Employee saved = repository.save(e);
        audit.record(actor, "STATUS_" + status, code, "exit date " + saved.getDateOfExit());
        return saved;
    }

    public ChangeRequest requestChange(String code, ChangeInput in, String actor) {
        Employee e = get(code);
        String type = in.type() == null ? "" : in.type().toUpperCase();
        ChangeRequest cr = new ChangeRequest();
        cr.employeeCode = code;
        cr.type = type;
        cr.requestedBy = actor;
        cr.note = in.note();
        switch (type) {
            case "CTC" -> {
                if (in.annualCtc() == null || in.annualCtc().signum() <= 0) {
                    throw new IllegalArgumentException("annualCtc must be positive");
                }
                cr.annualCtc = in.annualCtc();
                cr.effectiveFrom = in.effectiveFrom() != null ? in.effectiveFrom() : LocalDate.now();
            }
            case "BANK" -> {
                if (in.bankAccountNumber() == null || in.bankAccountNumber().isBlank()) {
                    throw new IllegalArgumentException("bankAccountNumber is required");
                }
                cr.bankAccountEncrypted = cipher.encrypt(in.bankAccountNumber().trim());
                cr.bankAccountLast4 = FieldCipher.last4(in.bankAccountNumber().trim());
                cr.bankIfsc = in.bankIfsc();
            }
            default -> throw new IllegalArgumentException("type must be CTC or BANK");
        }
        cr = changes.save(cr);
        audit.record(actor, "CHANGE_REQUESTED", code, type + (cr.bankAccountLast4 != null ? " ending " + cr.bankAccountLast4 : ""));
        if (!makerChecker) {
            return decide(cr.id, true, "auto-approved: maker-checker is off", actor);
        }
        return cr;
    }

    public List<ChangeRequest> changeRequests(String status) {
        return status == null || status.isBlank() ? changes.findAllByOrderByRequestedAtDesc()
                : changes.findByStatusOrderByRequestedAtDesc(status.toUpperCase());
    }

    public ChangeRequest decide(String id, boolean approve, String note, String actor) {
        ChangeRequest cr = changes.findById(id).orElseThrow(() -> new Exceptions.NotFound("change request not found"));
        if (!"PENDING".equals(cr.status)) {
            throw new Exceptions.Conflict("request is already " + cr.status);
        }
        if (makerChecker && actor.equals(cr.requestedBy)) {
            throw new Exceptions.Conflict("maker-checker: a different HR administrator must decide this request");
        }
        if (approve) {
            Employee e = get(cr.employeeCode);
            if ("CTC".equals(cr.type)) {
                applyCtc(e, cr.effectiveFrom, cr.annualCtc, actor);
            } else {
                e.setBankAccountEncrypted(cr.bankAccountEncrypted);
                e.setBankAccountLast4(cr.bankAccountLast4);
                if (cr.bankIfsc != null) e.setBankIfsc(cr.bankIfsc);
                e.setBankUpdatedAt(Instant.now());
            }
            repository.save(e);
        }
        cr.status = approve ? "APPROVED" : "REJECTED";
        cr.decidedBy = actor;
        cr.decidedAt = Instant.now();
        if (note != null && !note.isBlank()) cr.note = note;
        changes.save(cr);
        audit.record(actor, approve ? "CHANGE_APPROVED" : "CHANGE_REJECTED", cr.employeeCode, cr.type);
        return cr;
    }

    public PageResponse<Employee> search(String q, String department, String status, int page, int size) {
        int s = Math.max(1, Math.min(size, 1000));
        int p = Math.max(0, page);
        MongoTemplate mongoTemplate = mongo.getIfAvailable();
        if (mongoTemplate == null) {
            return searchInMemory(q, department, status, p, s);
        }
        List<Criteria> and = new ArrayList<>();
        if (q != null && !q.isBlank()) {
            Pattern pat = Pattern.compile(Pattern.quote(q.trim()), Pattern.CASE_INSENSITIVE);
            and.add(new Criteria().orOperator(Criteria.where("employeeCode").regex(pat),
                    Criteria.where("fullName").regex(pat), Criteria.where("email").regex(pat)));
        }
        if (department != null && !department.isBlank()) {
            and.add(Criteria.where("department").is(department));
        }
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
            and.add(Criteria.where("status").is(status.toUpperCase()));
        }
        Query query = new Query();
        if (!and.isEmpty()) {
            query.addCriteria(new Criteria().andOperator(and.toArray(new Criteria[0])));
        }
        long total = mongoTemplate.count(query, Employee.class);
        query.with(PageRequest.of(p, s, Sort.by("employeeCode")));
        List<Employee> content = mongoTemplate.find(query, Employee.class);
        return new PageResponse<>(content, p, s, total, (int) Math.ceil(total / (double) s));
    }

    private PageResponse<Employee> searchInMemory(String q, String department, String status, int p, int s) {
        String needle = q == null ? "" : q.trim().toLowerCase();
        List<Employee> matches = repository.findAll(Sort.by("employeeCode")).stream()
                .filter(e -> needle.isEmpty()
                        || (e.getEmployeeCode() != null && e.getEmployeeCode().toLowerCase().contains(needle))
                        || (e.getFullName() != null && e.getFullName().toLowerCase().contains(needle))
                        || (e.getEmail() != null && e.getEmail().toLowerCase().contains(needle)))
                .filter(e -> department == null || department.isBlank() || department.equals(e.getDepartment()))
                .filter(e -> status == null || status.isBlank() || "ALL".equalsIgnoreCase(status)
                        || status.equalsIgnoreCase(e.getStatus()))
                .toList();
        int from = Math.min(p * s, matches.size());
        List<Employee> content = matches.subList(from, Math.min(from + s, matches.size()));
        return new PageResponse<>(content, p, s, matches.size(), (int) Math.ceil(matches.size() / (double) s));
    }

    public ImportResult importCsv(String csv, String actor) {
        var rows = Csv.parse(csv);
        if (rows.isEmpty()) {
            throw new IllegalArgumentException("empty file");
        }
        Map<String, Integer> col = new LinkedHashMap<>();
        for (int i = 0; i < rows.get(0).size(); i++) {
            col.put(rows.get(0).get(i).toLowerCase(), i);
        }
        for (String required : List.of("employeecode", "fullname", "annualctc")) {
            if (!col.containsKey(required)) {
                throw new IllegalArgumentException("missing column: " + required);
            }
        }
        int created = 0, updated = 0;
        List<String> errors = new ArrayList<>();
        for (int r = 1; r < rows.size(); r++) {
            var row = rows.get(r);
            try {
                String code = cell(row, col, "employeecode");
                if (code.isBlank()) throw new IllegalArgumentException("employeeCode is empty");
                BigDecimal ctc = new BigDecimal(cell(row, col, "annualctc"));
                if (ctc.signum() <= 0) throw new IllegalArgumentException("annualCtc must be positive");
                String regime = cell(row, col, "taxregime").toUpperCase();
                if (!regime.isEmpty() && !regime.equals("OLD") && !regime.equals("NEW")) {
                    throw new IllegalArgumentException("taxRegime must be OLD or NEW");
                }
                String doj = cell(row, col, "dateofjoining");
                var existing = repository.findByEmployeeCode(code);
                Employee e = existing.orElseGet(Employee::new);
                boolean isNew = existing.isEmpty();
                e.setEmployeeCode(code);
                e.setFullName(cell(row, col, "fullname"));
                if (e.getFullName().isBlank()) throw new IllegalArgumentException("fullName is empty");
                e.setEmail(nullIfBlank(cell(row, col, "email")));
                e.setDepartment(nullIfBlank(cell(row, col, "department")));
                e.setDesignation(nullIfBlank(cell(row, col, "designation")));
                if (!doj.isBlank()) e.setDateOfJoining(LocalDate.parse(doj));
                if (!regime.isEmpty()) e.setTaxRegime(regime);
                e.setState(nullIfBlank(cell(row, col, "state")));
                e.setCostCentre(nullIfBlank(cell(row, col, "costcentre")));
                e.setSalaryStructure(nullIfBlank(cell(row, col, "salarystructure")));
                String bank = cell(row, col, "bankaccountnumber");
                String ifsc = cell(row, col, "bankifsc");
                if (isNew) {
                    e.setAnnualCtc(ctc);
                    e.setSalaryHistory(new ArrayList<>(List.of(new SalaryRevision(
                            e.getDateOfJoining() != null ? e.getDateOfJoining() : LocalDate.now(), ctc, actor))));
                    if (!bank.isBlank()) storeBank(e, bank);
                    if (!ifsc.isBlank()) e.setBankIfsc(ifsc);
                    repository.save(e);
                    created++;
                } else {
                    boolean ctcChanged = e.getAnnualCtc().compareTo(ctc) != 0;
                    if (makerChecker && (ctcChanged || !bank.isBlank())) {
                        errors.add("row " + (r + 1) + " (" + code + "): profile updated, but CTC/bank changes need a change request");
                    } else {
                        if (ctcChanged) applyCtc(e, LocalDate.now(), ctc, actor);
                        if (!bank.isBlank()) storeBank(e, bank);
                        if (!ifsc.isBlank()) e.setBankIfsc(ifsc);
                    }
                    repository.save(e);
                    updated++;
                }
            } catch (RuntimeException ex) {
                errors.add("row " + (r + 1) + ": " + ex.getMessage());
            }
        }
        audit.record(actor, "EMPLOYEES_IMPORTED", null, created + " created, " + updated + " updated, " + errors.size() + " errors");
        return new ImportResult(created, updated, errors);
    }

    public String exportCsv() {
        StringBuilder sb = new StringBuilder(Csv.row("employeeCode", "fullName", "email", "department", "designation",
                "dateOfJoining", "dateOfExit", "annualCtc", "taxRegime", "state", "costCentre", "salaryStructure", "status"));
        for (Employee e : repository.findAll(Sort.by("employeeCode"))) {
            sb.append(Csv.row(e.getEmployeeCode(), e.getFullName(), e.getEmail(), e.getDepartment(), e.getDesignation(),
                    e.getDateOfJoining(), e.getDateOfExit(), e.getAnnualCtc(), e.getTaxRegime(), e.getState(),
                    e.getCostCentre(), e.getSalaryStructure(), e.getStatus()));
        }
        return sb.toString();
    }

    public List<BankDetail> bankDetails(String actor) {
        List<BankDetail> out = repository.findByActiveTrueAndBankAccountEncryptedNotNull().stream()
                .map(e -> new BankDetail(e.getEmployeeCode(), cipher.decrypt(e.getBankAccountEncrypted()), e.getBankIfsc(), e.getBankUpdatedAt()))
                .toList();
        audit.record(actor, "BANK_DETAILS_READ", null, out.size() + " records");
        return out;
    }

    public Map<String, Object> exportPersonalData(String code, String actor) {
        Employee e = get(code);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("profile", e);
        out.put("changeRequests", changes.findAllByOrderByRequestedAtDesc().stream().filter(c -> code.equals(c.employeeCode)).toList());
        out.put("auditTrail", audit.recent(code, 500));
        audit.record(actor, "PERSONAL_DATA_EXPORTED", code, null);
        return out;
    }

    public Employee anonymise(String code, String actor) {
        Employee e = get(code);
        e.setFullName("ANONYMISED");
        e.setEmail(null);
        e.setBankAccountEncrypted(null);
        e.setBankAccountNumber(null);
        e.setBankAccountLast4(null);
        e.setBankIfsc(null);
        e.setStatus("EXITED");
        if (e.getDateOfExit() == null) e.setDateOfExit(LocalDate.now());
        repository.save(e);
        audit.record(actor, "EMPLOYEE_ANONYMISED", code, null);
        return e;
    }

    public List<Benchmark> benchmarks(int minCohort) {
        int min = Math.max(3, minCohort);
        Map<String, List<BigDecimal>> byDesignation = repository.findByActiveTrue().stream()
                .filter(e -> e.getDesignation() != null && !e.getDesignation().isBlank() && e.getAnnualCtc() != null)
                .collect(Collectors.groupingBy(Employee::getDesignation, Collectors.mapping(Employee::getAnnualCtc, Collectors.toList())));
        List<Benchmark> out = new ArrayList<>();
        byDesignation.forEach((d, list) -> {
            if (list.size() >= min) {
                List<BigDecimal> sorted = list.stream().sorted(Comparator.naturalOrder()).toList();
                out.add(new Benchmark(d, sorted.size(), sorted.get(0), sorted.get(sorted.size() / 2), sorted.get(sorted.size() - 1)));
            }
        });
        out.sort(Comparator.comparing(Benchmark::designation));
        return out;
    }

    public int rotateKeys(String actor) {
        int n = 0;
        for (Employee e : repository.findByActiveTrueAndBankAccountEncryptedNotNull()) {
            if (cipher.needsRotation(e.getBankAccountEncrypted())) {
                e.setBankAccountEncrypted(cipher.rotate(e.getBankAccountEncrypted()));
                repository.save(e);
                n++;
            }
        }
        audit.record(actor, "KEYS_ROTATED", null, n + " records re-encrypted");
        return n;
    }

    private void storeBank(Employee e, String plain) {
        if (plain != null && !plain.isBlank()) {
            e.setBankAccountEncrypted(cipher.encrypt(plain.trim()));
            e.setBankAccountLast4(FieldCipher.last4(plain.trim()));
            e.setBankUpdatedAt(Instant.now());
        }
        e.setBankAccountNumber(null);
    }

    private void applyCtc(Employee e, LocalDate effectiveFrom, BigDecimal ctc, String by) {
        List<SalaryRevision> h = new ArrayList<>(e.getSalaryHistory());
        if (h.isEmpty() && e.getAnnualCtc() != null) {
            h.add(new SalaryRevision(e.getDateOfJoining() != null ? e.getDateOfJoining() : LocalDate.of(1970, 1, 1), e.getAnnualCtc(), "baseline"));
        }
        h.removeIf(r -> r.effectiveFrom().equals(effectiveFrom));
        h.add(new SalaryRevision(effectiveFrom, ctc, by));
        h.sort(Comparator.comparing(SalaryRevision::effectiveFrom));
        e.setSalaryHistory(h);
        LocalDate today = LocalDate.now();
        h.stream().filter(r -> !r.effectiveFrom().isAfter(today)).reduce((a, b) -> b)
                .ifPresent(r -> e.setAnnualCtc(r.annualCtc()));
    }

    private static String cell(List<String> row, Map<String, Integer> col, String name) {
        Integer i = col.get(name);
        return i == null || i >= row.size() ? "" : row.get(i).trim();
    }

    private static String nullIfBlank(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
