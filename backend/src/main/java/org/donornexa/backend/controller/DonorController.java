package org.donornexa.backend.controller;

import org.donornexa.backend.dto.DonorRegistrationRequest;
import org.donornexa.backend.dto.DonorResponse;
import org.donornexa.backend.dto.DonorUpdateRequest;
import org.donornexa.backend.service.DonorService;
import org.donornexa.backend.security.AccountPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
@RequestMapping("/api/donors")
public class DonorController {

    private final DonorService donorService;

    public DonorController(DonorService donorService) {
        this.donorService = donorService;
    }

    @PostMapping
    public ResponseEntity<DonorResponse> register(
            @Valid @RequestBody DonorRegistrationRequest request) {
        DonorResponse donor = donorService.register(request);
        return ResponseEntity.created(URI.create("/api/donors/" + donor.id())).body(donor);
    }

    @GetMapping("/{id}")
    public DonorResponse findById(@PathVariable Long id, @AuthenticationPrincipal AccountPrincipal principal) {
        return donorService.findById(id, principal.getUserId());
    }

    @PutMapping("/{id}")
    public DonorResponse update(
            @PathVariable Long id, @Valid @RequestBody DonorUpdateRequest request,
            @AuthenticationPrincipal AccountPrincipal principal) {
        return donorService.update(id, principal.getUserId(), request);
    }
}
