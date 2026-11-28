package org.donornexa.backend.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.donornexa.backend.entity.BloodGroup;
import org.donornexa.backend.validation.ValidCnic;
import org.donornexa.backend.validation.ValidMobile;

import java.math.BigDecimal;
import java.time.LocalDate;

public record DonorUpdateRequest(
        @NotNull BloodGroup bloodGroup,
        @NotNull @Positive Long cityId,
        @NotNull @Positive BigDecimal weightKg,
        @NotNull @Past LocalDate dateOfBirth,
        @NotNull Boolean available,
        @Size(max = 150) String name,
        @ValidMobile String phone,
        @ValidCnic String cnic) {

    public DonorUpdateRequest(
            BloodGroup bloodGroup, Long cityId, BigDecimal weightKg,
            LocalDate dateOfBirth, Boolean available, String name, String phone) {
        this(bloodGroup, cityId, weightKg, dateOfBirth, available, name, phone, null);
    }
}
