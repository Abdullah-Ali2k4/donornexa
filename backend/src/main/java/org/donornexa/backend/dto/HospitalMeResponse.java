package org.donornexa.backend.dto;

import org.donornexa.backend.entity.HospitalVerificationStatus;

import java.time.OffsetDateTime;
import java.util.List;

public record HospitalMeResponse(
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
        OffsetDateTime updatedAt,
        List<InventoryItem> inventory) {

    public record InventoryItem(
            String bloodGroup,
            int unitsAvailable,
            OffsetDateTime updatedAt) {
    }
}
