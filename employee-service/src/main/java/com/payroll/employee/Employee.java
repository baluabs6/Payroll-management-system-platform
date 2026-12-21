package com.payroll.employee;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

@Document("employees")
public class Employee {

    public record SalaryRevision(LocalDate effectiveFrom, BigDecimal annualCtc, String approvedBy) {}

    @Id
    private String id;

    @Indexed(unique = true)
    @NotBlank
    private String employeeCode;

    @NotBlank
    private String fullName;

    @Email
    private String email;

    private String department;
    private String designation;
    private LocalDate dateOfJoining;
    private LocalDate dateOfExit;

    @NotNull
    @Positive
    private BigDecimal annualCtc;

    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private String bankAccountNumber;

    @JsonIgnore
    private String bankAccountEncrypted;

    private String bankIfsc;

    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private String bankAccountLast4;

    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private Instant bankUpdatedAt;

    @Pattern(regexp = "OLD|NEW", message = "taxRegime must be OLD or NEW")
    private String taxRegime = "NEW";

    private String state;
    private String costCentre;
    private String salaryStructure;

    @Pattern(regexp = "ACTIVE|ON_NOTICE|EXITED", message = "status must be ACTIVE, ON_NOTICE or EXITED")
    private String status = "ACTIVE";

    private boolean active = true;

    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private List<SalaryRevision> salaryHistory = new ArrayList<>();

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getEmployeeCode() { return employeeCode; }
    public void setEmployeeCode(String employeeCode) { this.employeeCode = employeeCode; }
    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getDepartment() { return department; }
    public void setDepartment(String department) { this.department = department; }
    public String getDesignation() { return designation; }
    public void setDesignation(String designation) { this.designation = designation; }
    public LocalDate getDateOfJoining() { return dateOfJoining; }
    public void setDateOfJoining(LocalDate dateOfJoining) { this.dateOfJoining = dateOfJoining; }
    public LocalDate getDateOfExit() { return dateOfExit; }
    public void setDateOfExit(LocalDate dateOfExit) { this.dateOfExit = dateOfExit; }
    public BigDecimal getAnnualCtc() { return annualCtc; }
    public void setAnnualCtc(BigDecimal annualCtc) { this.annualCtc = annualCtc; }
    public String getBankAccountNumber() { return bankAccountNumber; }
    public void setBankAccountNumber(String bankAccountNumber) { this.bankAccountNumber = bankAccountNumber; }
    public String getBankAccountEncrypted() { return bankAccountEncrypted; }
    public void setBankAccountEncrypted(String v) { this.bankAccountEncrypted = v; }
    public String getBankIfsc() { return bankIfsc; }
    public void setBankIfsc(String bankIfsc) { this.bankIfsc = bankIfsc; }
    public String getBankAccountLast4() { return bankAccountLast4; }
    public void setBankAccountLast4(String v) { this.bankAccountLast4 = v; }
    public Instant getBankUpdatedAt() { return bankUpdatedAt; }
    public void setBankUpdatedAt(Instant v) { this.bankUpdatedAt = v; }
    public String getTaxRegime() { return taxRegime; }
    public void setTaxRegime(String taxRegime) { this.taxRegime = taxRegime; }
    public String getState() { return state; }
    public void setState(String state) { this.state = state; }
    public String getCostCentre() { return costCentre; }
    public void setCostCentre(String costCentre) { this.costCentre = costCentre; }
    public String getSalaryStructure() { return salaryStructure; }
    public void setSalaryStructure(String salaryStructure) { this.salaryStructure = salaryStructure; }
    public String getStatus() { return status; }
    public boolean isActive() { return active; }
    public List<SalaryRevision> getSalaryHistory() { return salaryHistory; }
    public void setSalaryHistory(List<SalaryRevision> h) { this.salaryHistory = h == null ? new ArrayList<>() : h; }

    public void setStatus(String status) {
        this.status = status;
        this.active = !"EXITED".equals(status);
    }

    public void setActive(boolean active) {
        this.active = active;
        if (!active) {
            this.status = "EXITED";
        } else if ("EXITED".equals(this.status)) {
            this.status = "ACTIVE";
        }
    }
}
