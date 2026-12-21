package com.payroll.employee;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

final class Actor {
    private Actor() {}

    static String current() {
        return name(SecurityContextHolder.getContext().getAuthentication());
    }

    static String name(Authentication a) {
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

    static String employeeCode(Authentication a) {
        return a instanceof JwtAuthenticationToken t ? t.getToken().getClaimAsString("employee_code") : null;
    }
}
