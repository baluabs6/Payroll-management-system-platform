package com.payroll.payroll.support;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

public final class Actor {
    private Actor() {}

    public static String current() {
        return name(SecurityContextHolder.getContext().getAuthentication());
    }

    public static String name(Authentication a) {
        if (a instanceof JwtAuthenticationToken t) {
            Jwt jwt = t.getToken();
            for (String claim : new String[]{"preferred_username", "upn", "email", "name"}) {
                String v = jwt.getClaimAsString(claim);
                if (v != null && !v.isBlank()) {
                    return v;
                }
            }
            return jwt.getSubject();
        }
        return a == null ? "system" : a.getName();
    }

    public static boolean hasRole(Authentication a, String role) {
        return a != null && a.getAuthorities().stream().anyMatch(g -> g.getAuthority().equals("ROLE_" + role));
    }

    public static boolean isAdmin(Authentication a) {
        return hasRole(a, "PAYROLL_ADMIN") || hasRole(a, "HR_ADMIN");
    }

    public static String employeeCode(Authentication a) {
        return a instanceof JwtAuthenticationToken t ? t.getToken().getClaimAsString("employee_code") : null;
    }

    public static void requireSelfOrAdmin(Authentication a, String employeeCode) {
        String own = employeeCode(a);
        if (!isAdmin(a) && (own == null || !own.equals(employeeCode))) {
            throw new org.springframework.security.access.AccessDeniedException("not your employee record");
        }
    }
}
