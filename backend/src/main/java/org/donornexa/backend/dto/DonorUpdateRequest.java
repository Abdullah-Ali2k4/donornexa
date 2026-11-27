package org.donornexa.backend.dto;

import org.donornexa.backend.entity.BloodGroup;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

public record DonorUpdateRequest(
        @NotNull BloodGroup bloodGroup,
        @NotNull @Positive Long cityId,
        @NotNull @Positive BigDecimal weightKg,
        @NotNull @Past LocalDate dateOfBirth,
        @NotNull Boolean available,
        @Size(max = 150) String name,
        @Size(max = 20) String phone) {
}
