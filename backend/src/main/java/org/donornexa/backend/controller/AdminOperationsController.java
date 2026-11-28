package org.donornexa.backend.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.donornexa.backend.dto.AdminOperationDtos.AdminSettingsResponse;
import org.donornexa.backend.dto.AdminOperationDtos.CityMutationRequest;
import org.donornexa.backend.dto.AdminOperationDtos.HospitalRejectionRequest;
import org.donornexa.backend.dto.AdminOperationDtos.HospitalVerificationResponse;
import org.donornexa.backend.dto.AdminOperationDtos.UpdateAdminSettingsRequest;
import org.donornexa.backend.dto.AdminOperationDtos.UserBlockStatusResponse;
import org.donornexa.backend.dto.CityResponse;
import org.donornexa.backend.security.AccountPrincipal;
import org.donornexa.backend.service.AdminOperationsService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/admin")
public class AdminOperationsController {

    private final AdminOperationsService service;

    public AdminOperationsController(AdminOperationsService service) {
        this.service = service;
    }

    @PostMapping("/hospitals/{hospitalId}/verify")
    public HospitalVerificationResponse verifyHospital(
            @PathVariable long hospitalId,
            @AuthenticationPrincipal AccountPrincipal principal,
            HttpServletRequest httpRequest) {
        return service.verifyHospital(hospitalId, principal.getUserId(), httpRequest.getRemoteAddr());
    }

    @PostMapping("/hospitals/{hospitalId}/reject")
    public HospitalVerificationResponse rejectHospital(
            @PathVariable long hospitalId,
            @Valid @RequestBody HospitalRejectionRequest request,
            @AuthenticationPrincipal AccountPrincipal principal,
            HttpServletRequest httpRequest) {
        return service.rejectHospital(hospitalId, request.reason(), principal.getUserId(), httpRequest.getRemoteAddr());
    }

    @PostMapping("/users/{userId}/block")
    public UserBlockStatusResponse blockUser(
            @PathVariable long userId,
            @AuthenticationPrincipal AccountPrincipal principal,
            HttpServletRequest httpRequest) {
        return service.blockUser(userId, principal.getUserId(), httpRequest.getRemoteAddr());
    }

    @PostMapping("/users/{userId}/unblock")
    public UserBlockStatusResponse unblockUser(
            @PathVariable long userId,
            @AuthenticationPrincipal AccountPrincipal principal,
            HttpServletRequest httpRequest) {
        return service.unblockUser(userId, principal.getUserId(), httpRequest.getRemoteAddr());
    }

    @GetMapping("/cities")
    public List<CityResponse> listCities() {
        return service.listCities();
    }

    @PostMapping("/cities")
    public ResponseEntity<CityResponse> createCity(
            @Valid @RequestBody CityMutationRequest request,
            @AuthenticationPrincipal AccountPrincipal principal,
            HttpServletRequest httpRequest) {
        CityResponse created = service.createCity(request, principal.getUserId(), httpRequest.getRemoteAddr());
        return ResponseEntity.created(URI.create("/api/admin/cities/" + created.id())).body(created);
    }

    @PutMapping("/cities/{cityId}")
    public CityResponse updateCity(
            @PathVariable long cityId,
            @Valid @RequestBody CityMutationRequest request,
            @AuthenticationPrincipal AccountPrincipal principal,
            HttpServletRequest httpRequest) {
        return service.updateCity(cityId, request, principal.getUserId(), httpRequest.getRemoteAddr());
    }

    @DeleteMapping("/cities/{cityId}")
    public ResponseEntity<Void> deleteCity(
            @PathVariable long cityId,
            @AuthenticationPrincipal AccountPrincipal principal,
            HttpServletRequest httpRequest) {
        service.deleteCity(cityId, principal.getUserId(), httpRequest.getRemoteAddr());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/settings")
    public AdminSettingsResponse getSettings() {
        return service.getSettings();
    }

    @PutMapping("/settings")
    public AdminSettingsResponse updateSettings(
            @Valid @RequestBody UpdateAdminSettingsRequest request,
            @AuthenticationPrincipal AccountPrincipal principal,
            HttpServletRequest httpRequest) {
        return service.updateSettings(request.cooldownDays(), principal.getUserId(), httpRequest.getRemoteAddr());
    }
}
