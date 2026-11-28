package org.donornexa.backend.dto;

import java.util.List;

public record DonationHistoryResponse(
        int totalDonations,
        List<String> badges,
        List<DonationHistoryItem> donations) {
}
