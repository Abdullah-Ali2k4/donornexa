package org.donornexa.backend.dto;

import org.donornexa.backend.entity.BloodGroup;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

public record DonorRegistrationRequest(
        @NotBlank @Email @Size(max = 255) String email,
        @NotBlank @Size(min = 8, max = 72) String password,
        @NotNull BloodGroup bloodGroup,
        @NotBlank @Size(max = 100) String city,
        @NotNull @Positive BigDecimal weightKg,
        @NotNull @Past LocalDate dateOfBirth,
        Boolean available) {

    public DonorRegistrationRequest {
        if (available == null) {
            available = true;
        }
    }
}
