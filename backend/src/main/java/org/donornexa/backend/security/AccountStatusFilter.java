package org.donornexa.backend.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

// Created inside SecurityFilterChain, not registered a second time as a servlet filter.
public class AccountStatusFilter extends OncePerRequestFilter {
    private final AccountDetailsService accounts;
    private final SecurityErrorHandler errors;

    public AccountStatusFilter(AccountDetailsService accounts, SecurityErrorHandler errors) {
        this.accounts = accounts;
        this.errors = errors;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken)) {
            AccountPrincipal fresh = authentication.getPrincipal() instanceof AccountPrincipal principal
                    ? accounts.refresh(principal.getUserId()).orElse(null) : null;
            if (fresh == null || !fresh.isEnabled()) {
                new SecurityContextLogoutHandler().logout(request, response, authentication);
                errors.commence(request, response, new InsufficientAuthenticationException("Account unavailable"));
                return;
            }
            var refreshed = UsernamePasswordAuthenticationToken.authenticated(fresh, null, fresh.getAuthorities());
            refreshed.setDetails(authentication.getDetails());
            SecurityContextHolder.getContext().setAuthentication(refreshed);
        }
        chain.doFilter(request, response);
    }
}
