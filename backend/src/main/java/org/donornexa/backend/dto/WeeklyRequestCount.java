package org.donornexa.backend.dto;

import java.time.LocalDate;

public record WeeklyRequestCount(
        LocalDate weekStart,
        long requestCount) {
}
