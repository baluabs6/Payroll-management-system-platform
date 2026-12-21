package com.payroll.payroll.support;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "payroll")
public class PayrollProperties {

    private boolean approvalRequired = true;
    private boolean makerChecker = true;
    private String company = "Acme Pvt Ltd";
    private String debitAccount = "0000000000";
    private String portalUrl = "http://localhost:5173";
    private int retentionYears = 7;
    private int asyncThreshold = 500;
    private final Features features = new Features();

    public boolean isApprovalRequired() { return approvalRequired; }
    public void setApprovalRequired(boolean v) { this.approvalRequired = v; }
    public boolean isMakerChecker() { return makerChecker; }
    public void setMakerChecker(boolean v) { this.makerChecker = v; }
    public String getCompany() { return company; }
    public void setCompany(String v) { this.company = v; }
    public String getDebitAccount() { return debitAccount; }
    public void setDebitAccount(String v) { this.debitAccount = v; }
    public String getPortalUrl() { return portalUrl; }
    public void setPortalUrl(String v) { this.portalUrl = v; }
    public int getRetentionYears() { return retentionYears; }
    public void setRetentionYears(int v) { this.retentionYears = v; }
    public int getAsyncThreshold() { return asyncThreshold; }
    public void setAsyncThreshold(int v) { this.asyncThreshold = v; }
    public Features getFeatures() { return features; }

    public static class Features {
        private boolean loans = true;
        private boolean adjustments = true;
        private boolean leave = true;
        private boolean attendance = true;
        private boolean reports = true;
        private boolean taxDeclarations = true;

        public boolean isLoans() { return loans; }
        public void setLoans(boolean v) { this.loans = v; }
        public boolean isAdjustments() { return adjustments; }
        public void setAdjustments(boolean v) { this.adjustments = v; }
        public boolean isLeave() { return leave; }
        public void setLeave(boolean v) { this.leave = v; }
        public boolean isAttendance() { return attendance; }
        public void setAttendance(boolean v) { this.attendance = v; }
        public boolean isReports() { return reports; }
        public void setReports(boolean v) { this.reports = v; }
        public boolean isTaxDeclarations() { return taxDeclarations; }
        public void setTaxDeclarations(boolean v) { this.taxDeclarations = v; }
    }

    public void requireFeature(String name) {
        boolean on = switch (name) {
            case "loans" -> features.loans;
            case "adjustments" -> features.adjustments;
            case "leave" -> features.leave;
            case "attendance" -> features.attendance;
            case "reports" -> features.reports;
            case "taxDeclarations" -> features.taxDeclarations;
            default -> true;
        };
        if (!on) {
            throw new Exceptions.FeatureDisabled(name);
        }
    }
}
