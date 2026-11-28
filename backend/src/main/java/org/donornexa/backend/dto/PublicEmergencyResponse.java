package org.donornexa.backend.dto;

import org.donornexa.backend.entity.BloodGroup;
import org.donornexa.backend.entity.Urgency;

import java.time.OffsetDateTime;

public record PublicEmergencyResponse(
        BloodGroup bloodGroup,
        String city,
        Urgency urgency,
        OffsetDateTime requiredBy) {
}
