package com.payroll.payroll.client;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.List;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

@FeignClient(name = "employee-service", url = "${clients.employee-service.url:http://employee-service:8081}")
public interface EmployeeClient {

    @GetMapping("/api/employees/search")
    PageDto<EmployeeDto> search(@RequestParam("status") String status, @RequestParam("page") int page,
                                @RequestParam("size") int size);

    @GetMapping("/api/employees/{employeeCode}")
    EmployeeDto byCode(@PathVariable("employeeCode") String employeeCode);

    @GetMapping("/api/employees/bank-details")
    List<BankDetail> bankDetails();

    record PageDto<T>(List<T> content, int page, int size, long totalElements, int totalPages) {}

    record SalaryRevision(LocalDate effectiveFrom, BigDecimal annualCtc) {}

    record BankDetail(String employeeCode, String accountNumber, String ifsc, Instant bankUpdatedAt) {}

    record EmployeeDto(String employeeCode, String fullName, String email, String department, String designation,
                       LocalDate dateOfJoining, LocalDate dateOfExit, BigDecimal annualCtc, String taxRegime,
                       String status, boolean active, String state, String costCentre, String salaryStructure,
                       List<SalaryRevision> salaryHistory) {

        public BigDecimal ctcFor(YearMonth period) {
            if (salaryHistory != null && !salaryHistory.isEmpty()) {
                LocalDate end = period.atEndOfMonth();
                var effective = salaryHistory.stream()
                        .filter(r -> r.effectiveFrom() != null && !r.effectiveFrom().isAfter(end))
                        .max(Comparator.comparing(SalaryRevision::effectiveFrom));
                if (effective.isPresent()) {
                    return effective.get().annualCtc();
                }
            }
            return annualCtc;
        }
    }
}
