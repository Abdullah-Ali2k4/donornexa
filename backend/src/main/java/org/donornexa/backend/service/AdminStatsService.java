package org.donornexa.backend.service;

import org.donornexa.backend.dto.DemandVsSupplyPoint;
import org.donornexa.backend.dto.FulfilmentRateResponse;
import org.donornexa.backend.dto.RequestsPerWeekResponse;
import org.donornexa.backend.dto.WeeklyRequestCount;
import org.donornexa.backend.repository.AdminStatsRepository;
import org.donornexa.backend.repository.AdminStatsRepository.FulfilmentAggregate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class AdminStatsService {
    private static final int DEFAULT_WEEKS = 12;
    private static final long MAX_RANGE_DAYS = 1826L;

    private final AdminStatsRepository repository;
    private final Clock clock;

    public AdminStatsService(AdminStatsRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public RequestsPerWeekResponse getRequestsPerWeek(LocalDate from, LocalDate to) {
        DateRange range = resolveRange(from, to);
        ZoneId zone = clock.getZone();

        List<OffsetDateTime> timestamps = repository.findRequestCreationTimestamps(
                range.startInclusive(zone), range.endExclusive(zone), zone);

        LocalDate firstMonday = range.from().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate lastMonday = range.to().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));

        Map<LocalDate, Long> buckets = new LinkedHashMap<>();
        for (LocalDate week = firstMonday; !week.isAfter(lastMonday); week = week.plusWeeks(1)) {
            buckets.put(week, 0L);
        }

        for (OffsetDateTime createdAt : timestamps) {
            LocalDate weekStart = createdAt.atZoneSameInstant(zone)
                    .toLocalDate()
                    .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            buckets.computeIfPresent(weekStart, (k, count) -> count + 1L);
        }

        List<WeeklyRequestCount> weeks = new ArrayList<>(buckets.size());
        long total = 0L;
        for (Map.Entry<LocalDate, Long> entry : buckets.entrySet()) {
            weeks.add(new WeeklyRequestCount(entry.getKey(), entry.getValue()));
            total += entry.getValue();
        }
        return new RequestsPerWeekResponse(range.from(), range.to(), total, weeks);
    }

    @Transactional(readOnly = true)
    public List<DemandVsSupplyPoint> getDemandVsSupply() {
        OffsetDateTime asOf = OffsetDateTime.now(clock);
        return repository.findDemandVsSupply(asOf);
    }

    @Transactional(readOnly = true)
    public FulfilmentRateResponse getFulfilmentRate(LocalDate from, LocalDate to) {
        DateRange range = resolveRange(from, to);
        ZoneId zone = clock.getZone();
        OffsetDateTime start = range.startInclusive(zone);
        OffsetDateTime end = range.endExclusive(zone);

        FulfilmentAggregate agg = repository.findFulfilmentCohort(start, end);
        long cancelled = repository.countCancelledRequests(start, end);

        if (agg.cohortRequests() == 0 || agg.totalRequestedUnits() == 0) {
            return new FulfilmentRateResponse(
                    range.from(),
                    range.to(),
                    false,
                    null,
                    "No data",
                    agg.cohortRequests(),
                    cancelled,
                    agg.totalRequestedUnits(),
                    agg.totalCompletedUnits());
        }

        BigDecimal pct = BigDecimal.valueOf(agg.totalCompletedUnits())
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(agg.totalRequestedUnits()), 2, RoundingMode.HALF_UP);

        return new FulfilmentRateResponse(
                range.from(),
                range.to(),
                true,
                pct,
                null,
                agg.cohortRequests(),
                cancelled,
                agg.totalRequestedUnits(),
                agg.totalCompletedUnits());
    }

    private DateRange resolveRange(LocalDate from, LocalDate to) {
        LocalDate effectiveTo = to != null ? to : LocalDate.now(clock);
        LocalDate effectiveFrom = from != null
                ? from
                : effectiveTo.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(DEFAULT_WEEKS - 1L);
        if (effectiveFrom.isAfter(effectiveTo)) {
            throw new IllegalArgumentException("from date must not be after to date");
        }
        if (ChronoUnit.DAYS.between(effectiveFrom, effectiveTo) > MAX_RANGE_DAYS) {
            throw new IllegalArgumentException("Date range must not exceed 5 years");
        }
        return new DateRange(effectiveFrom, effectiveTo);
    }

    private record DateRange(LocalDate from, LocalDate to) {
        OffsetDateTime startInclusive(ZoneId zone) {
            return from.atStartOfDay(zone).toOffsetDateTime();
        }

        OffsetDateTime endExclusive(ZoneId zone) {
            return to.plusDays(1).atStartOfDay(zone).toOffsetDateTime();
        }
    }
}
