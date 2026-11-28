package org.donornexa.backend.repository;

import org.donornexa.backend.dto.PublicEmergencyResponse;
import org.donornexa.backend.entity.BloodGroup;
import org.donornexa.backend.entity.Urgency;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

@Repository
public class PublicBoardRepository {

    private final JdbcTemplate jdbc;

    public PublicBoardRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long countActiveRequests(OffsetDateTime asOf) {
        Long count = jdbc.queryForObject("""
                SELECT COUNT(*)
                FROM blood_requests r
                JOIN hospitals h ON h.id = r.hospital_id
                WHERE r.status = 'OPEN'
                  AND r.expires_at > ?
                  AND r.units_fulfilled < r.units_needed
                  AND h.verification_status = 'VERIFIED'
                """, Long.class, asOf);
        return count == null ? 0L : count;
    }

    public long countRegisteredDonors() {
        Long count = jdbc.queryForObject("""
                SELECT COUNT(*)
                FROM donors d
                JOIN users u ON u.id = d.user_id
                WHERE u.active = TRUE
                  AND u.user_role = 'DONOR'
                """, Long.class);
        return count == null ? 0L : count;
    }

    public long sumUnitsFulfilled() {
        Long total = jdbc.queryForObject(
                "SELECT COALESCE(SUM(units), 0) FROM donations",
                Long.class);
        return total == null ? 0L : total;
    }

    public List<PublicEmergencyResponse> findActiveEmergencies(OffsetDateTime asOf, ZoneId zone) {
        return jdbc.query("""
                SELECT r.blood_group, c.name AS city_name, r.urgency, r.expires_at
                FROM blood_requests r
                JOIN hospitals h ON h.id = r.hospital_id
                JOIN cities c ON c.id = h.city_id
                WHERE r.status = 'OPEN'
                  AND r.expires_at > ?
                  AND r.units_fulfilled < r.units_needed
                  AND h.verification_status = 'VERIFIED'
                ORDER BY
                    CASE r.urgency
                        WHEN 'CRITICAL' THEN 0
                        WHEN 'URGENT' THEN 1
                        ELSE 2
                    END ASC,
                    r.expires_at ASC,
                    r.created_at ASC,
                    r.id ASC
                """, (rs, rowNum) -> new PublicEmergencyResponse(
                BloodGroup.fromValue(rs.getString("blood_group")),
                rs.getString("city_name"),
                Urgency.valueOf(rs.getString("urgency")),
                rs.getObject("expires_at", OffsetDateTime.class)
                        .atZoneSameInstant(zone)
                        .toOffsetDateTime()), asOf);
    }
}
