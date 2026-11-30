package org.donornexa.backend.controller;

import jakarta.validation.Valid;
import org.donornexa.backend.dto.HospitalMeResponse;
import org.donornexa.backend.dto.HospitalRegistrationRequest;
import org.donornexa.backend.dto.HospitalResponse;
import org.donornexa.backend.security.AccountPrincipal;
import org.donornexa.backend.service.FileStorageService;
import org.donornexa.backend.service.HospitalService;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
@RequestMapping("/api")
public class HospitalController {
    private final HospitalService hospitalService;

    public HospitalController(HospitalService hospitalService) {
        this.hospitalService = hospitalService;
    }

    @PostMapping(path = "/hospitals/register", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<HospitalResponse> register(
            @Valid @ModelAttribute HospitalRegistrationRequest request) {
        HospitalResponse hospital = hospitalService.register(request);
        return ResponseEntity.created(URI.create("/api/hospitals/" + hospital.id())).body(hospital);
    }

    @GetMapping("/hospitals/me")
    public HospitalMeResponse ownProfile(@AuthenticationPrincipal AccountPrincipal principal) {
        return hospitalService.findOwnProfile(principal.getUserId());
    }

    @GetMapping("/hospitals/me/licence")
    public ResponseEntity<byte[]> downloadOwnLicence(@AuthenticationPrincipal AccountPrincipal principal) {
        return download(hospitalService.loadOwnLicence(principal.getUserId()));
    }

    @GetMapping("/admin/hospitals/{hospitalId}/licence")
    public ResponseEntity<byte[]> downloadForAdmin(@PathVariable Long hospitalId) {
        return download(hospitalService.loadLicenceForAdmin(hospitalId));
    }

    private ResponseEntity<byte[]> download(FileStorageService.StoredFile file) {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .contentLength(file.content().length)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename("hospital-licence.pdf").build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.noStore())
                .body(file.content());
    }
}
