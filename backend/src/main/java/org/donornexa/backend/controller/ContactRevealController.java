package org.donornexa.backend.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.donornexa.backend.dto.MatchSummaryResponse;
import org.donornexa.backend.dto.RevealedContactResponse;
import org.donornexa.backend.security.AccountPrincipal;
import org.donornexa.backend.service.ContactRevealService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/requests/{requestId}/matches")
public class ContactRevealController {

    private final ContactRevealService contactRevealService;

    public ContactRevealController(ContactRevealService contactRevealService) {
        this.contactRevealService = contactRevealService;
    }

    @GetMapping
    public List<MatchSummaryResponse> listMatches(
            @PathVariable long requestId,
            @AuthenticationPrincipal AccountPrincipal principal) {
        return contactRevealService.listMatches(requestId, principal.getUserId());
    }

    @PostMapping("/{matchId}/reveal")
    public ResponseEntity<RevealedContactResponse> reveal(
            @PathVariable long requestId,
            @PathVariable long matchId,
            @AuthenticationPrincipal AccountPrincipal principal,
            HttpServletRequest httpRequest) {
        RevealedContactResponse response = contactRevealService.revealDonorContact(
                requestId, matchId, principal.getUserId(), httpRequest.getRemoteAddr());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(response);
    }
}
