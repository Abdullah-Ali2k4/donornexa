package org.donornexa.backend.service;

import org.donornexa.backend.dto.RequestLifecycleResponse;
import org.donornexa.backend.exception.BusinessRuleException;
import org.donornexa.backend.exception.ResourceNotFoundException;
import org.donornexa.backend.repository.HospitalRequestLifecycleRepository;
import org.donornexa.backend.repository.HospitalRequestLifecycleRepository.HospitalRow;
import org.donornexa.backend.repository.HospitalRequestLifecycleRepository.LockedRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

@Service
public class HospitalRequestLifecycleService {
    public static final int CANCELLATION_TRUST_PENALTY = 10;
    public static final int MIN_TRUST_SCORE = 0;

    private static final String ENTITY_BLOOD_REQUEST = "BLOOD_REQUEST";
    private static final String ENTITY_REQUEST_MATCH = "REQUEST_MATCH";
    private static final String ENTITY_HOSPITAL = "HOSPITAL";
    private static final String STATUS_VERIFIED = "VERIFIED";
    private static final String STATUS_OPEN = "OPEN";
    private static final String STATUS_CLOSED = "CLOSED";
    private static final String STATUS_CANCELLED = "CANCELLED";
    private static final String STATUS_PENDING = "PENDING";
    private static final String STATUS_WITHDRAWN = "WITHDRAWN";

    private final HospitalRequestLifecycleRepository repository;
    private final AuditService auditService;
    private final Clock clock;

    public HospitalRequestLifecycleService(
            HospitalRequestLifecycleRepository repository, AuditService auditService, Clock clock) {
        this.repository = repository;
        this.auditService = auditService;
        this.clock = clock;
    }

    @Transactional
    public RequestLifecycleResponse close(long requestId, long actorUserId, String ipAddress) {
        return transition(requestId, actorUserId, ipAddress, true);
    }

    @Transactional
    public RequestLifecycleResponse cancel(long requestId, long actorUserId, String ipAddress) {
        return transition(requestId, actorUserId, ipAddress, false);
    }

    private RequestLifecycleResponse transition(
            long requestId, long actorUserId, String ipAddress, boolean closeOperation) {
        // Lock hospital before blood_request to match BloodRequestService.create() and prevent deadlocks.
        HospitalRow hospital = repository.lockHospitalByUserId(actorUserId)
                .orElseThrow(() -> new AccessDeniedException("Hospital account is required"));
        if (!STATUS_VERIFIED.equals(hospital.verificationStatus())) {
            throw new AccessDeniedException("Only verified hospitals can manage blood requests");
        }

        LockedRequest request = repository.lockRequest(requestId)
                .filter(row -> row.hospitalId() == hospital.id())
                .orElseThrow(() -> new ResourceNotFoundException("Blood request not found: " + requestId));

        Instant nowInstant = clock.instant();
        if (!STATUS_OPEN.equals(request.status())) {
            throw new BusinessRuleException("Only open blood requests can be closed or cancelled");
        }
        if (!nowInstant.isBefore(request.expiresAt())) {
            throw new BusinessRuleException("Expired blood requests cannot be closed or cancelled");
        }

        int completedUnits = repository.sumCompletedDonationUnits(requestId);
        if (closeOperation && completedUnits < 1) {
            throw new BusinessRuleException(
                    "Only requests with at least one completed donation can be closed; cancel instead");
        }
        if (!closeOperation && completedUnits > 0) {
            throw new BusinessRuleException(
                    "Requests with completed donations cannot be cancelled; close instead");
        }

        OffsetDateTime now = OffsetDateTime.ofInstant(nowInstant, clock.getZone());
        String targetStatus = closeOperation ? STATUS_CLOSED : STATUS_CANCELLED;
        String action = closeOperation ? "CLOSE" : "CANCEL";

        if (repository.updateRequestStatus(requestId, targetStatus, now) != 1) {
            throw new BusinessRuleException("Blood request status changed concurrently");
        }
        auditService.record(ENTITY_BLOOD_REQUEST, requestId, action, STATUS_OPEN, targetStatus, actorUserId, ipAddress);

        List<Long> pendingMatchIds = repository.findPendingMatchIds(requestId);
        int withdrawn = 0;
        for (Long matchId : pendingMatchIds) {
            if (repository.markMatchWithdrawn(matchId) == 1) {
                auditService.record(ENTITY_REQUEST_MATCH, matchId, "WITHDRAW",
                        STATUS_PENDING, STATUS_WITHDRAWN, actorUserId, ipAddress);
                withdrawn++;
            }
        }

        int acceptedOffers = repository.countAcceptedMatches(requestId);
        int trustScore = hospital.trustScore();
        boolean penaltyApplied = false;

        if (!closeOperation && acceptedOffers > 0) {
            int nextTrustScore = Math.max(MIN_TRUST_SCORE, trustScore - CANCELLATION_TRUST_PENALTY);
            repository.decrementHospitalTrustScore(hospital.id(), CANCELLATION_TRUST_PENALTY, now);
            auditService.record(ENTITY_HOSPITAL, hospital.id(), "TRUST_PENALTY",
                    String.valueOf(trustScore), String.valueOf(nextTrustScore), actorUserId, ipAddress);
            trustScore = nextTrustScore;
            penaltyApplied = true;
        }

        return new RequestLifecycleResponse(
                requestId,
                hospital.id(),
                targetStatus,
                request.unitsNeeded(),
                request.unitsFulfilled(),
                withdrawn,
                acceptedOffers,
                trustScore,
                penaltyApplied);
    }
}
