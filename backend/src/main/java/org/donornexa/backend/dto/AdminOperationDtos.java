package org.donornexa.backend.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class AdminOperationDtos {

    private AdminOperationDtos() {
    }

    public record HospitalRejectionRequest(
            @NotBlank(message = "Rejection reason is required")
            @Size(max = 500, message = "Rejection reason must not exceed 500 characters")
            String reason) {
    }

    public record HospitalVerificationResponse(
            long hospitalId,
            String verificationStatus,
            String rejectionReason) {
    }

    public record UserBlockStatusResponse(
            long userId,
            String role,
            boolean active,
            int withdrawnMatches,
            int cancelledRequests) {
    }

    public record CityMutationRequest(
            @NotBlank(message = "City name is required")
            @Size(max = 100, message = "City name must not exceed 100 characters")
            String name,
            @Size(max = 100, message = "Province must not exceed 100 characters")
            String province) {
    }

    public record AdminSettingsResponse(int cooldownDays) {
    }

    public record UpdateAdminSettingsRequest(
            @NotNull(message = "cooldownDays is required")
            @Min(value = 1, message = "cooldownDays must be between 1 and 365")
            @Max(value = 365, message = "cooldownDays must be between 1 and 365")
            Integer cooldownDays) {
    }
}
