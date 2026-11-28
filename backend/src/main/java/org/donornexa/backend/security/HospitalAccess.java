package org.donornexa.backend.security;

import org.donornexa.backend.entity.UserRole;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component
public class HospitalAccess {
    private final JdbcTemplate jdbc;

    public HospitalAccess(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean isVerified(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof AccountPrincipal principal)
                || principal.getRole() != UserRole.HOSPITAL) {
            return false;
        }
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM hospitals
                WHERE user_id=? AND verification_status='VERIFIED')
                """, Boolean.class, principal.getUserId()));
    }
}
