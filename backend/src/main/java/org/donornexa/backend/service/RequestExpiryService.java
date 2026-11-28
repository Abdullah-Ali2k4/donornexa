package org.donornexa.backend.service;

import org.donornexa.backend.repository.RequestExpiryRepository;
import org.donornexa.backend.repository.RequestExpiryRepository.RequestState;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;

@Service
public class RequestExpiryService {
    private static final String REQUEST = "BLOOD_REQUEST";
    private static final String MATCH = "REQUEST_MATCH";
    private static final String OPEN = "OPEN";
    private static final String EXPIRED = "EXPIRED";
    private static final String PENDING = "PENDING";
    private static final String NO_RESPONSE = "NO_RESPONSE";

    private final RequestExpiryRepository repository;
    private final AuditService auditService;
    private final Clock clock;

    public RequestExpiryService(RequestExpiryRepository repository, AuditService auditService, Clock clock) {
        this.repository = repository;
        this.auditService = auditService;
        this.clock = clock;
    }

    @Transactional
    public int expireOverdueRequests() {
        OffsetDateTime asOf = OffsetDateTime.now(clock);
        List<Long> candidates = repository.findOverdueOpenRequestIds(asOf);
        int expiredCount = 0;
        for (Long requestId : candidates) {
            RequestState request = repository.lockRequest(requestId).orElse(null);
            if (request == null || !OPEN.equals(request.status()) || request.expiresAt().isAfter(asOf)) {
                continue;
            }

            List<Long> pendingMatchIds = repository.findPendingMatchIds(requestId);
            if (repository.markRequestExpired(requestId, asOf) != 1) {
                continue;
            }
            auditService.record(REQUEST, requestId, "EXPIRE", OPEN, EXPIRED, null, null);

            for (Long matchId : pendingMatchIds) {
                if (repository.markMatchNoResponse(matchId) == 1) {
                    auditService.record(MATCH, matchId, "NO_RESPONSE",
                            PENDING, NO_RESPONSE, null, null);
                }
            }
            expiredCount++;
        }
        return expiredCount;
    }
}
