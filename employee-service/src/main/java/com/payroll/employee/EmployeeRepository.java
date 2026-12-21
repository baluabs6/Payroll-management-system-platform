package com.payroll.employee;

import java.util.List;
import java.util.Optional;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface EmployeeRepository extends MongoRepository<Employee, String> {
    Optional<Employee> findByEmployeeCode(String employeeCode);
    List<Employee> findByActiveTrue();
    List<Employee> findByActiveTrueAndBankAccountEncryptedNotNull();
}
