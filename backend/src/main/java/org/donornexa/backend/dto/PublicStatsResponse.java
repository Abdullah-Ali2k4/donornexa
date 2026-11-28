package org.donornexa.backend.dto;

import java.time.OffsetDateTime;

public record PublicStatsResponse(
        long activeRequests,
        long registeredDonors,
        long unitsFulfilled,
        OffsetDateTime serverNow) {
}
