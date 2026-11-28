package org.donornexa.backend.scheduling;

import org.donornexa.backend.service.RequestExpiryService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class RequestExpiryScheduler {
    private final RequestExpiryService expiryService;

    public RequestExpiryScheduler(RequestExpiryService expiryService) {
        this.expiryService = expiryService;
    }

    @Scheduled(
            fixedRateString = "${donornexa.expiry.fixed-rate-ms:300000}",
            initialDelayString = "${donornexa.expiry.initial-delay-ms:300000}")
    public void expireOverdueRequests() {
        expiryService.expireOverdueRequests();
    }
}
