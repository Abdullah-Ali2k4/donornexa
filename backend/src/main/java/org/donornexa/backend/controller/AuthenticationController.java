package org.donornexa.backend.controller;

import org.donornexa.backend.entity.UserRole;
import org.donornexa.backend.security.AccountPrincipal;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AuthenticationController {
    public record CsrfResponse(String token, String headerName, String parameterName) {
    }

    public record CurrentAccount(Long userId, String email, UserRole role) {
    }

    @GetMapping("/api/csrf")
    public ResponseEntity<CsrfResponse> csrf(CsrfToken token) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new CsrfResponse(token.getToken(), token.getHeaderName(), token.getParameterName()));
    }

    @GetMapping("/api/me")
    public CurrentAccount me(@AuthenticationPrincipal AccountPrincipal principal) {
        return new CurrentAccount(principal.getUserId(), principal.getUsername(), principal.getRole());
    }
}
