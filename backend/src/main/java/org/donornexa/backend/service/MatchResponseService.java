package org.donornexa.backend.service;

import org.donornexa.backend.dto.MatchResponseResult;
import org.donornexa.backend.exception.BusinessRuleException;
import org.donornexa.backend.repository.MatchResponseRepository;
import org.donornexa.backend.repository.MatchResponseRepository.LockedRequest;
import org.donornexa.backend.repository.MatchResponseRepository.MatchRecord;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;

@Service
public class MatchResponseService {
    private static final String ENTITY_REQUEST_MATCH = "REQUEST_MATCH";
    private static final String STATUS_OPEN = "OPEN";
    private static final String STATUS_PENDING = "PENDING";
    private static final String STATUS_ACCEPTED = "ACCEPTED";
    private static final String STATUS_DECLINED = "DECLINED";
    private static final int MAX_DECLINE_REASON_LENGTH = 500;

    private final MatchResponseRepository repository;
    private final AuditService auditService;
    private final Clock clock;

    public MatchResponseService(MatchResponseRepository repository, AuditService auditService, Clock clock) {
        this.repository = repository;
        this.auditService = auditService;
        this.clock = clock;
    }

    @Transactional
    public MatchResponseResult accept(long requestId, long actorUserId, String ipAddress) {
        LockedRequest request = repository.lockRequest(requestId)
                .orElseThrow(() -> new BusinessRuleException("Blood request offer is not available"));
        Instant now = clock.instant();
        if (!STATUS_OPEN.equals(request.status())) {
            throw new BusinessRuleException("Only open blood requests can be accepted");
        }
        if (!now.isBefore(request.expiresAt())) {
            throw new BusinessRuleException("Expired blood requests cannot be accepted");
        }

        MatchRecord match = requirePendingMatchForActor(requestId, actorUserId);

        int reservedBefore = repository.countAcceptedMatches(requestId);
        int completedUnits = repository.sumCompletedDonationUnits(requestId);
        int remainingBefore = request.unitsNeeded() - completedUnits - reservedBefore;
        if (remainingBefore <= 0) {
            throw new BusinessRuleException("All requested units are already reserved or fulfilled");
        }

        OffsetDateTime respondedAt = OffsetDateTime.ofInstant(now, clock.getZone());
        if (repository.markAccepted(match.id(), respondedAt) != 1) {
            throw new BusinessRuleException("Offer has already been resolved");
        }
        auditService.record(ENTITY_REQUEST_MATCH, match.id(), "ACCEPT",
                STATUS_PENDING, STATUS_ACCEPTED, actorUserId, ipAddress);

        return new MatchResponseResult(
                match.id(),
                requestId,
                STATUS_ACCEPTED,
                respondedAt,
                null,
                request.unitsNeeded(),
                completedUnits,
                reservedBefore + 1,
                remainingBefore - 1);
    }

    @Transactional
    public MatchResponseResult decline(long requestId, long actorUserId, String rawReason, String ipAddress) {
        String normalizedReason = normalizeReason(rawReason);

        LockedRequest request = repository.lockRequest(requestId)
                .orElseThrow(() -> new BusinessRuleException("Blood request offer is not available"));
        MatchRecord match = requirePendingMatchForActor(requestId, actorUserId);

        OffsetDateTime respondedAt = OffsetDateTime.ofInstant(clock.instant(), clock.getZone());
        if (repository.markDeclined(match.id(), normalizedReason, respondedAt) != 1) {
            throw new BusinessRuleException("Offer has already been resolved");
        }
        auditService.record(ENTITY_REQUEST_MATCH, match.id(), "DECLINE",
                STATUS_PENDING, STATUS_DECLINED, actorUserId, ipAddress);

        int reservedUnits = repository.countAcceptedMatches(requestId);
        int completedUnits = repository.sumCompletedDonationUnits(requestId);
        int remainingCapacity = Math.max(0, request.unitsNeeded() - completedUnits - reservedUnits);

        return new MatchResponseResult(
                match.id(),
                requestId,
                STATUS_DECLINED,
                respondedAt,
                normalizedReason,
                request.unitsNeeded(),
                completedUnits,
                reservedUnits,
                remainingCapacity);
    }

    private MatchRecord requirePendingMatchForActor(long requestId, long actorUserId) {
        long donorId = repository.findDonorIdByUserId(actorUserId)
                .orElseThrow(() -> new BusinessRuleException("No pending offer found for this donor"));
        MatchRecord match = repository.findMatch(requestId, donorId)
                .orElseThrow(() -> new BusinessRuleException("No pending offer found for this donor"));
        if (!STATUS_PENDING.equals(match.status())) {
            throw new BusinessRuleException("Offer has already been resolved");
        }
        return match;
    }

    private String normalizeReason(String rawReason) {
        if (rawReason == null || rawReason.isBlank()) {
            return null;
        }
        String trimmed = rawReason.trim();
        if (trimmed.length() > MAX_DECLINE_REASON_LENGTH) {
            throw new BusinessRuleException("Decline reason must be at most 500 characters");
        }
        return trimmed;
    }
}
