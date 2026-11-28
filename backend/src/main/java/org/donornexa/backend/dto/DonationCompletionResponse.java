package org.donornexa.backend.dto;

import java.time.LocalDate;

public record DonationCompletionResponse(
        long donationId,
        long matchId,
        long requestId,
        long donorId,
        int units,
        LocalDate donatedOn,
        String bloodGroup,
        int unitsFulfilled,
        int unitsNeeded,
        String requestStatus,
        int hospitalInventoryUnits) {
}
