package org.donornexa.backend.dto;

import org.donornexa.backend.entity.BloodGroup;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

public record DonorUpdateRequest(
        @NotNull BloodGroup bloodGroup,
        @NotBlank @Size(max = 100) String city,
        @NotNull @Positive BigDecimal weightKg,
        @NotNull @Past LocalDate dateOfBirth,
        @NotNull Boolean available) {
}
