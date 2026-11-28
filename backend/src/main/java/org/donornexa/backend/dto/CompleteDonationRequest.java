package org.donornexa.backend.dto;

import jakarta.validation.constraints.Min;

public record CompleteDonationRequest(
        @Min(value = 1, message = "Donation units must be at least 1")
        Integer units) {
}
