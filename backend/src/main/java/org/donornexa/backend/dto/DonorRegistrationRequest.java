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
import java.util.Locale;

public record DonorRegistrationRequest(
        @NotBlank @Email @Size(max = 255) String email,
        @NotBlank @Size(min = 8, max = 72) String password,
        @NotNull BloodGroup bloodGroup,
        @NotNull @Positive Long cityId,
        @NotNull @Positive BigDecimal weightKg,
        @NotNull @Past LocalDate dateOfBirth,
        Boolean available,
        @Size(max = 150) String name,
        @Size(max = 20) String phone) {

    public DonorRegistrationRequest {
        if (email != null) {
            email = email.trim().toLowerCase(Locale.ROOT);
        }
        if (available == null) {
            available = true;
        }
    }
}
