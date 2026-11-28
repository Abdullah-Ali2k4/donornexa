package org.donornexa.backend.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.donornexa.backend.dto.BloodRequestResponse;
import org.donornexa.backend.dto.CreateBloodRequestRequest;
import org.donornexa.backend.security.AccountPrincipal;
import org.donornexa.backend.service.BloodRequestService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/requests")
public class BloodRequestController {

    private final BloodRequestService bloodRequestService;

    public BloodRequestController(BloodRequestService bloodRequestService) {
        this.bloodRequestService = bloodRequestService;
    }

    @PostMapping
    public ResponseEntity<BloodRequestResponse> create(
            @Valid @RequestBody CreateBloodRequestRequest request,
            @AuthenticationPrincipal AccountPrincipal principal,
            HttpServletRequest httpRequest) {
        BloodRequestResponse created = bloodRequestService.create(
                request, principal.getUserId(), httpRequest.getRemoteAddr());
        return ResponseEntity.created(URI.create("/api/requests/" + created.id())).body(created);
    }

    @GetMapping
    public List<BloodRequestResponse> list(@AuthenticationPrincipal AccountPrincipal principal) {
        return bloodRequestService.listForHospital(principal.getUserId());
    }

    @GetMapping("/{requestId}")
    public BloodRequestResponse getById(
            @PathVariable long requestId,
            @AuthenticationPrincipal AccountPrincipal principal) {
        return bloodRequestService.getForHospital(requestId, principal.getUserId());
    }
}
