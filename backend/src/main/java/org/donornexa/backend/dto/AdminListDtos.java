package org.donornexa.backend.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

public final class AdminListDtos {

    private AdminListDtos() {
    }

    public record UserListItem(
            long id,
            String email,
            String name,
            String role,
            boolean active,
            OffsetDateTime createdAt) {
    }

    public record DonorListItem(
            long id,
            long userId,
            String name,
            String email,
            String bloodGroup,
            long cityId,
            String city,
            BigDecimal weightKg,
            LocalDate dateOfBirth,
            boolean available,
            LocalDate lastDonationDate) {
    }

    public record HospitalListItem(
            long id,
            long userId,
            String name,
            String email,
            long cityId,
            String city,
            String verificationStatus,
            int trustScore,
            OffsetDateTime createdAt) {
    }

    public record BloodRequestListItem(
            long id,
            long hospitalId,
            String hospitalName,
            String city,
            String bloodGroup,
            int unitsNeeded,
            int unitsFulfilled,
            String urgency,
            String status,
            OffsetDateTime createdAt,
            OffsetDateTime expiresAt) {
    }

    public record DonationListItem(
            long id,
            long matchId,
            long requestId,
            long donorId,
            String donorName,
            long hospitalId,
            String hospitalName,
            String bloodGroup,
            int units,
            LocalDate donatedOn,
            String verifiedByDisplay) {
    }

    public record AuditLogListItem(
            long id,
            String entity,
            Long entityId,
            String action,
            String oldValue,
            String newValue,
            Long actorUserId,
            String actorDisplay,
            String actorRole,
            String ipAddress,
            OffsetDateTime occurredAt) {
    }
}
