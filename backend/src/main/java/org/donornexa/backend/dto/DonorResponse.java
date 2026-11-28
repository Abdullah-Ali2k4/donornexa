package org.donornexa.backend.dto;

import org.donornexa.backend.entity.BloodGroup;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

public record DonorResponse(
        Long id,
        Long userId,
        String email,
        BloodGroup bloodGroup,
        Long cityId,
        String city,
        BigDecimal weightKg,
        LocalDate dateOfBirth,
        boolean available,
        LocalDate lastDonationDate,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        String name,
        String phone,
        String cnic,
        LocalDate eligibleAgainOn,
        boolean cooldownEligible,
        boolean hasPhoto) {
}
