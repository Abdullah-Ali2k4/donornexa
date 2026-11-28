package org.donornexa.backend.dto;

import jakarta.validation.constraints.NotNull;

public record AvailabilityUpdateRequest(@NotNull Boolean available) {
}
