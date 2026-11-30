package org.donornexa.backend.controller;

import org.donornexa.backend.dto.DonorRegistrationRequest;
import org.donornexa.backend.dto.AvailabilityUpdateRequest;
import org.donornexa.backend.dto.DonationHistoryResponse;
import org.donornexa.backend.dto.DonorMatchResponse;
import org.donornexa.backend.dto.DonorResponse;
import org.donornexa.backend.dto.DonorUpdateRequest;
import org.donornexa.backend.service.DonorService;
import org.donornexa.backend.security.AccountPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.net.URI;
import java.util.List;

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

    @GetMapping("/me")
    public DonorResponse ownProfile(@AuthenticationPrincipal AccountPrincipal principal) {
        return donorService.findOwnProfile(principal.getUserId());
    }

    @PatchMapping("/me/availability")
    public DonorResponse updateAvailability(
            @Valid @RequestBody AvailabilityUpdateRequest request,
            @AuthenticationPrincipal AccountPrincipal principal) {
        return donorService.updateAvailability(principal.getUserId(), request.available());
    }

    @GetMapping("/me/donations")
    public DonationHistoryResponse donationHistory(@AuthenticationPrincipal AccountPrincipal principal) {
        return donorService.findOwnDonationHistory(principal.getUserId());
    }

    @GetMapping("/me/matches")
    public List<DonorMatchResponse> ownMatches(@AuthenticationPrincipal AccountPrincipal principal) {
        return donorService.findOwnMatches(principal.getUserId());
    }

    @PutMapping(path = "/me/photo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Void> updatePhoto(
            @RequestParam("photo") MultipartFile photo,
            @AuthenticationPrincipal AccountPrincipal principal) {
        donorService.updatePhoto(principal.getUserId(), photo);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me/photo")
    public ResponseEntity<byte[]> ownPhoto(@AuthenticationPrincipal AccountPrincipal principal) {
        var photo = donorService.loadOwnPhoto(principal.getUserId());
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(photo.contentType()))
                .contentLength(photo.content().length)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.inline()
                                .filename("donor-photo." + ("image/png".equals(photo.contentType()) ? "png" : "jpg"))
                                .build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.noStore())
                .body(photo.content());
    }
}
