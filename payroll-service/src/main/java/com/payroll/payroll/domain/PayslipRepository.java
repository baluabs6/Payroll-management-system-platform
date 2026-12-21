package com.payroll.payroll.domain;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PayslipRepository extends JpaRepository<Payslip, UUID> {

    Optional<Payslip> findByEmployeeCodeAndPayPeriodAndStatusIn(String employeeCode, String payPeriod, Collection<String> statuses);

    List<Payslip> findByPayPeriodAndStatusIn(String payPeriod, Collection<String> statuses);

    Page<Payslip> findByPayPeriodAndStatusIn(String payPeriod, Collection<String> statuses, Pageable pageable);

    List<Payslip> findByEmployeeCodeAndStatusInOrderByPayPeriodDesc(String employeeCode, Collection<String> statuses);

    List<Payslip> findByEmployeeCodeAndPayPeriodOrderByRevisionDesc(String employeeCode, String payPeriod);

    List<Payslip> findByEmployeeCodeAndPayPeriodGreaterThanEqualAndPayPeriodLessThanAndStatusIn(
            String employeeCode, String from, String toExclusive, Collection<String> statuses);

    List<Payslip> findByEmployeeCodeAndPayPeriodGreaterThanEqualAndPayPeriodLessThanEqualAndStatusIn(
            String employeeCode, String from, String toInclusive, Collection<String> statuses);

    List<Payslip> findByRunIdAndStatus(UUID runId, String status);
}
