package org.donornexa.backend.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record DonorMatchResponse(
        long matchId,
        long requestId,
        String hospitalName,
        String city,
        String bloodGroup,
        int unitsNeeded,
        int unitsFulfilled,
        String urgency,
        String requestStatus,
        OffsetDateTime requiredBy,
        String ward,
        String notes,
        BigDecimal score,
        String matchStatus,
        OffsetDateTime respondedAt,
        String declineReason) {
}
