package org.donornexa.backend.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.donornexa.backend.entity.BloodGroup;
import org.donornexa.backend.entity.Urgency;
import org.donornexa.backend.validation.FutureByClock;

import java.time.OffsetDateTime;

public record CreateBloodRequestRequest(
        @NotNull BloodGroup bloodGroup,
        @NotNull @Min(1) Integer unitsNeeded,
        @NotNull Urgency urgency,
        @NotNull @FutureByClock(message = "requiredBy must be in the future") OffsetDateTime requiredBy,
        @Size(max = 100) String ward,
        @Size(max = 2000) String notes) {
}
