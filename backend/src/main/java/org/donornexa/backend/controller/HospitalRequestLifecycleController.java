package org.donornexa.backend.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.donornexa.backend.dto.RequestLifecycleResponse;
import org.donornexa.backend.security.AccountPrincipal;
import org.donornexa.backend.service.HospitalRequestLifecycleService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/requests")
public class HospitalRequestLifecycleController {

    private final HospitalRequestLifecycleService service;

    public HospitalRequestLifecycleController(HospitalRequestLifecycleService service) {
        this.service = service;
    }

    @PostMapping("/{requestId}/close")
    public RequestLifecycleResponse close(
            @PathVariable long requestId,
            @AuthenticationPrincipal AccountPrincipal principal,
            HttpServletRequest httpRequest) {
        return service.close(requestId, principal.getUserId(), httpRequest.getRemoteAddr());
    }

    @PostMapping("/{requestId}/cancel")
    public RequestLifecycleResponse cancel(
            @PathVariable long requestId,
            @AuthenticationPrincipal AccountPrincipal principal,
            HttpServletRequest httpRequest) {
        return service.cancel(requestId, principal.getUserId(), httpRequest.getRemoteAddr());
    }
}
