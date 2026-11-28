package org.donornexa.backend.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * Contact-free matched donor view returned to the owning hospital.
 * Intentionally excludes direct contact fields (phone, email, name, cnic)
 * so pre-accept responses can never leak personal contact details.
 */
public record MatchSummaryResponse(
        long matchId,
        long requestId,
        long donorId,
        String bloodGroup,
        String city,
        String maskedPhone,
        BigDecimal score,
        String status,
        OffsetDateTime respondedAt,
        String declineReason) {
}
