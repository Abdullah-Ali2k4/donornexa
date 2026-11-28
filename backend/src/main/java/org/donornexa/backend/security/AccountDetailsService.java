package org.donornexa.backend.security;

import org.donornexa.backend.entity.UserRole;
import org.donornexa.backend.validation.InputPatterns;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
public class AccountDetailsService implements UserDetailsService {
    private final JdbcTemplate jdbc;

    public AccountDetailsService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public AccountPrincipal loadUserByUsername(String email) {
        return jdbc.query("""
                SELECT id, email, password_hash, user_role, active
                FROM users WHERE LOWER(email)=?
                """, (row, index) -> new AccountPrincipal(row.getLong("id"), row.getString("email"),
                row.getString("password_hash"), UserRole.valueOf(row.getString("user_role")), row.getBoolean("active")),
                InputPatterns.normalizeEmail(email)).stream().findFirst()
                .orElseThrow(() -> new UsernameNotFoundException("Invalid email or password"));
    }

    // Deliberately bypass session/JPA caches. Password hashes are not loaded on refresh.
    public Optional<AccountPrincipal> refresh(Long userId) {
        return jdbc.query("SELECT id, email, user_role, active FROM users WHERE id=?",
                (row, index) -> new AccountPrincipal(row.getLong("id"), row.getString("email"), "",
                        UserRole.valueOf(row.getString("user_role")), row.getBoolean("active")), userId)
                .stream().findFirst();
    }
}
