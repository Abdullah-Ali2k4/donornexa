package org.donornexa.backend.dto;

public record RequestLifecycleResponse(
        long requestId,
        long hospitalId,
        String status,
        int unitsNeeded,
        int unitsFulfilled,
        int withdrawnOffers,
        int preservedAcceptedOffers,
        int trustScore,
        boolean trustPenaltyApplied) {
}
