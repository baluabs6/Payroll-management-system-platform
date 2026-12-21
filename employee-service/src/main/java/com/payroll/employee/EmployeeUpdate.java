package com.payroll.employee;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.time.LocalDate;

public record EmployeeUpdate(
        @NotBlank String fullName,
        @Email String email,
        String department,
        String designation,
        LocalDate dateOfJoining,
        @NotNull @Positive BigDecimal annualCtc,
        String bankAccountNumber,
        String bankIfsc,
        @Pattern(regexp = "OLD|NEW", message = "taxRegime must be OLD or NEW") String taxRegime,
        String state,
        String costCentre,
        String salaryStructure) {

    void applyTo(Employee e) {
        e.setFullName(fullName);
        e.setEmail(email);
        e.setDepartment(department);
        e.setDesignation(designation);
        e.setDateOfJoining(dateOfJoining);
        if (taxRegime != null) e.setTaxRegime(taxRegime);
        if (state != null) e.setState(state);
        if (costCentre != null) e.setCostCentre(costCentre);
        if (salaryStructure != null) e.setSalaryStructure(salaryStructure);
    }
}
