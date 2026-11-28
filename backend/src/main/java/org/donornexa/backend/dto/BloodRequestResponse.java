package org.donornexa.backend.dto;

import org.donornexa.backend.entity.BloodGroup;
import org.donornexa.backend.entity.Urgency;

import java.time.OffsetDateTime;

public record BloodRequestResponse(
        long id,
        long hospitalId,
        String hospitalName,
        BloodGroup bloodGroup,
        int unitsNeeded,
        int unitsFulfilled,
        Urgency urgency,
        String status,
        OffsetDateTime requiredBy,
        String ward,
        String notes,
        OffsetDateTime createdAt,
        int matchedDonorCount) {
}
