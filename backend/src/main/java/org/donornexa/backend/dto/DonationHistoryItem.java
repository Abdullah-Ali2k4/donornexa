package org.donornexa.backend.dto;

import java.time.LocalDate;

public record DonationHistoryItem(
        long donationId,
        long requestId,
        LocalDate donatedOn,
        int units,
        String bloodGroup,
        long hospitalId,
        String hospitalName) {
}
