package org.donornexa.backend.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.donornexa.backend.dto.DeclineMatchRequest;
import org.donornexa.backend.dto.MatchResponseResult;
import org.donornexa.backend.security.AccountPrincipal;
import org.donornexa.backend.service.MatchResponseService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/requests")
public class MatchResponseController {

    private final MatchResponseService matchResponseService;

    public MatchResponseController(MatchResponseService matchResponseService) {
        this.matchResponseService = matchResponseService;
    }

    @PostMapping("/{requestId}/accept")
    public MatchResponseResult accept(
            @PathVariable long requestId,
            @AuthenticationPrincipal AccountPrincipal principal,
            HttpServletRequest httpRequest) {
        return matchResponseService.accept(requestId, principal.getUserId(), httpRequest.getRemoteAddr());
    }

    @PostMapping("/{requestId}/decline")
    public MatchResponseResult decline(
            @PathVariable long requestId,
            @Valid @RequestBody(required = false) DeclineMatchRequest body,
            @AuthenticationPrincipal AccountPrincipal principal,
            HttpServletRequest httpRequest) {
        String reason = body == null ? null : body.reason();
        return matchResponseService.decline(requestId, principal.getUserId(), reason, httpRequest.getRemoteAddr());
    }
}
