package org.donornexa.backend.dto;

import java.time.LocalDate;
import java.util.List;

public record RequestsPerWeekResponse(
        LocalDate from,
        LocalDate to,
        long totalRequests,
        List<WeeklyRequestCount> weeks) {
}
