package org.donornexa.backend.dto;

import org.donornexa.backend.entity.HospitalVerificationStatus;

import java.time.OffsetDateTime;

public record HospitalResponse(
        Long id,
        Long userId,
        String email,
        String name,
        Long cityId,
        String city,
        String phone,
        String licenceNo,
        HospitalVerificationStatus verificationStatus,
        int trustScore,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt) {
}
