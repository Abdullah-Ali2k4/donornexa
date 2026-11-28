package org.donornexa.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.donornexa.backend.entity.BloodGroup;
import org.donornexa.backend.validation.InputPatterns;
import org.donornexa.backend.validation.ValidCnic;
import org.donornexa.backend.validation.ValidEmail;
import org.donornexa.backend.validation.ValidMobile;

import java.math.BigDecimal;
import java.time.LocalDate;

public record DonorRegistrationRequest(
        @NotBlank @Size(max = 255) @ValidEmail String email,
        @NotBlank @Size(min = 8, max = 72) String password,
        @NotNull BloodGroup bloodGroup,
        @NotNull @Positive Long cityId,
        @NotNull @Positive BigDecimal weightKg,
        @NotNull @Past LocalDate dateOfBirth,
        Boolean available,
        @Size(max = 150) String name,
        @ValidMobile String phone,
        @ValidCnic String cnic) {

    public DonorRegistrationRequest {
        email = InputPatterns.normalizeEmail(email);
        if (available == null) {
            available = true;
        }
    }

    public DonorRegistrationRequest(
            String email, String password, BloodGroup bloodGroup, Long cityId,
            BigDecimal weightKg, LocalDate dateOfBirth, Boolean available,
            String name, String phone) {
        this(email, password, bloodGroup, cityId, weightKg, dateOfBirth, available, name, phone, null);
    }
}
