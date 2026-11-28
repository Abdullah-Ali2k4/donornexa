package org.donornexa.backend.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

public record FulfilmentRateResponse(
        LocalDate from,
        LocalDate to,
        boolean hasData,
        BigDecimal fulfilmentPct,
        String message,
        long cohortRequests,
        long cancelledRequests,
        long totalRequestedUnits,
        long totalCompletedUnits) {
}
