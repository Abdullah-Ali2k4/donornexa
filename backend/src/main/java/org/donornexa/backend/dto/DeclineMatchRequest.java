package org.donornexa.backend.dto;

import jakarta.validation.constraints.Size;

public record DeclineMatchRequest(
        @Size(max = 500, message = "Decline reason must be at most 500 characters")
        String reason) {
}
