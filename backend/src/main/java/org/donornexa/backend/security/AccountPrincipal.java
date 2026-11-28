package org.donornexa.backend.security;

import org.donornexa.backend.entity.UserRole;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;

import java.util.List;

public class AccountPrincipal extends User {
    private static final long serialVersionUID = 1L;

    private final Long userId;
    private final UserRole role;

    public AccountPrincipal(Long userId, String email, String passwordHash, UserRole role, boolean active) {
        super(email, passwordHash, active, true, true, true,
                List.of(new SimpleGrantedAuthority("ROLE_" + role.name())));
        this.userId = userId;
        this.role = role;
    }

    public Long getUserId() {
        return userId;
    }

    public UserRole getRole() {
        return role;
    }
}
