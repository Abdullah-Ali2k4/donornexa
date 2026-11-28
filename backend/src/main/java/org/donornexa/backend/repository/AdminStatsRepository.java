package org.donornexa.backend.repository;

import org.donornexa.backend.dto.DemandVsSupplyPoint;
import org.donornexa.backend.entity.BloodGroup;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;

@Repository
public class AdminStatsRepository {

    private final JdbcTemplate jdbc;

    public AdminStatsRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<OffsetDateTime> findRequestCreationTimestamps(
            OffsetDateTime fromInclusive, OffsetDateTime toExclusive, ZoneId zone) {
        return jdbc.query("""
                SELECT created_at
                FROM blood_requests
                WHERE created_at >= ?
                  AND created_at < ?
                ORDER BY created_at ASC
                """, (rs, rowNum) -> rs.getObject("created_at", OffsetDateTime.class)
                .atZoneSameInstant(zone)
                .toOffsetDateTime(), fromInclusive, toExclusive);
    }

    public List<DemandVsSupplyPoint> findDemandVsSupply(OffsetDateTime asOf) {
        List<DemandVsSupplyPoint> points = jdbc.query("""
                WITH completed AS (
                    SELECT m.request_id, COALESCE(SUM(d.units), 0) AS units
                    FROM donations d
                    JOIN request_matches m ON m.id = d.match_id
                    GROUP BY m.request_id
                ), demand AS (
                    SELECT r.blood_group,
                           SUM(CASE
                               WHEN r.units_needed - COALESCE(c.units, 0) > 0
                               THEN r.units_needed - COALESCE(c.units, 0)
                               ELSE 0
                           END) AS units
                    FROM blood_requests r
                    LEFT JOIN completed c ON c.request_id = r.id
                    WHERE r.status = 'OPEN'
                      AND r.expires_at > ?
                    GROUP BY r.blood_group
                ), supply AS (
                    SELECT blood_group, SUM(units_available) AS units
                    FROM blood_inventory
                    GROUP BY blood_group
                )
                SELECT g.donor_group AS blood_group,
                       COALESCE(d.units, 0) AS demand_units,
                       COALESCE(s.units, 0) AS supply_units
                FROM (SELECT DISTINCT donor_group FROM blood_compatibility) g
                LEFT JOIN demand d ON d.blood_group = g.donor_group
                LEFT JOIN supply s ON s.blood_group = g.donor_group
                """, (rs, rowNum) -> new DemandVsSupplyPoint(
                BloodGroup.fromValue(rs.getString("blood_group")),
                rs.getLong("demand_units"),
                rs.getLong("supply_units")), asOf);
        points.sort(Comparator.comparingInt(p -> p.bloodGroup().ordinal()));
        return points;
    }

    public FulfilmentAggregate findFulfilmentCohort(OffsetDateTime fromInclusive, OffsetDateTime toExclusive) {
        return jdbc.queryForObject("""
                WITH completed AS (
                    SELECT m.request_id, COALESCE(SUM(d.units), 0) AS units
                    FROM donations d
                    JOIN request_matches m ON m.id = d.match_id
                    GROUP BY m.request_id
                )
                SELECT COUNT(*) AS cohort_requests,
                       COALESCE(SUM(r.units_needed), 0) AS total_requested_units,
                       COALESCE(SUM(COALESCE(c.units, 0)), 0) AS total_completed_units
                FROM blood_requests r
                LEFT JOIN completed c ON c.request_id = r.id
                WHERE r.created_at >= ?
                  AND r.created_at < ?
                  AND r.status IN ('FULFILLED', 'EXPIRED', 'CLOSED')
                """, (rs, rowNum) -> new FulfilmentAggregate(
                rs.getLong("cohort_requests"),
                rs.getLong("total_requested_units"),
                rs.getLong("total_completed_units")), fromInclusive, toExclusive);
    }

    public long countCancelledRequests(OffsetDateTime fromInclusive, OffsetDateTime toExclusive) {
        Long count = jdbc.queryForObject("""
                SELECT COUNT(*)
                FROM blood_requests
                WHERE created_at >= ?
                  AND created_at < ?
                  AND status = 'CANCELLED'
                """, Long.class, fromInclusive, toExclusive);
        return count == null ? 0L : count;
    }

    public record FulfilmentAggregate(
            long cohortRequests,
            long totalRequestedUnits,
            long totalCompletedUnits) {
    }
}
