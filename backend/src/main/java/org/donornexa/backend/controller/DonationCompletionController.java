package org.donornexa.backend.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.donornexa.backend.dto.CompleteDonationRequest;
import org.donornexa.backend.dto.DonationCompletionResponse;
import org.donornexa.backend.security.AccountPrincipal;
import org.donornexa.backend.service.DonationCompletionService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/requests/{requestId}/matches/{matchId}")
public class DonationCompletionController {

    private final DonationCompletionService completionService;

    public DonationCompletionController(DonationCompletionService completionService) {
        this.completionService = completionService;
    }

    @PostMapping("/complete")
    public DonationCompletionResponse complete(
            @PathVariable long requestId,
            @PathVariable long matchId,
            @Valid @RequestBody(required = false) CompleteDonationRequest body,
            @AuthenticationPrincipal AccountPrincipal principal,
            HttpServletRequest httpRequest) {
        Integer units = body == null ? null : body.units();
        return completionService.complete(
                requestId, matchId, units, principal.getUserId(), httpRequest.getRemoteAddr());
    }
}
