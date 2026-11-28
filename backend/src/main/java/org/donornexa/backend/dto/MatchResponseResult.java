package org.donornexa.backend.dto;

import java.time.OffsetDateTime;

public record MatchResponseResult(
        long matchId,
        long requestId,
        String status,
        OffsetDateTime respondedAt,
        String declineReason,
        int unitsNeeded,
        int completedUnits,
        int reservedUnits,
        int remainingCapacity) {
}
