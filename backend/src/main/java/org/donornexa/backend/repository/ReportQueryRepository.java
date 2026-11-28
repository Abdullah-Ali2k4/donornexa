package org.donornexa.backend.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Documented SQL queries and view projections supporting CEP section 7(d) and 7(g).
 */
@Repository
public class ReportQueryRepository {

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public ReportQueryRepository(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * Reads the v_request_fulfilment SQL VIEW (Flyway V9) ordered newest-first.
     */
    public List<RequestFulfilmentSummary> findRequestFulfilment() {
        return jdbc.query("""
                SELECT request_id,
                       hospital_id,
                       hospital_name,
                       city_name,
                       blood_group,
                       urgency,
                       status,
                       units_needed,
                       units_fulfilled,
                       donated_units,
                       remaining_units,
                       fulfilment_pct,
                       total_matches,
                       accepted_matches,
                       completed_matches,
                       donation_count,
                       last_donated_on,
                       created_at,
                       expires_at
                FROM v_request_fulfilment
                ORDER BY created_at DESC, request_id DESC
                """, (rs, rowNum) -> mapFulfilmentRow(rs));
    }

    public Optional<RequestFulfilmentSummary> findRequestFulfilmentById(long requestId) {
        List<RequestFulfilmentSummary> rows = jdbc.query("""
                SELECT request_id,
                       hospital_id,
                       hospital_name,
                       city_name,
                       blood_group,
                       urgency,
                       status,
                       units_needed,
                       units_fulfilled,
                       donated_units,
                       remaining_units,
                       fulfilment_pct,
                       total_matches,
                       accepted_matches,
                       completed_matches,
                       donation_count,
                       last_donated_on,
                       created_at,
                       expires_at
                FROM v_request_fulfilment
                WHERE request_id = ?
                """, (rs, rowNum) -> mapFulfilmentRow(rs), requestId);
        return rows.stream().findFirst();
    }

    /**
     * Query 4 (CEP section 7g): Multi-table JOIN returning one donor's completed donation history,
     * ordered newest first, without exposing hospital contact numbers or free-text request notes.
     */
    public List<DonorDonationHistoryRow> findDonorDonationHistory(long donorId) {
        return jdbc.query("""
                SELECT d.id AS donation_id,
                       d.match_id,
                       r.id AS request_id,
                       r.blood_group,
                       d.units,
                       d.donated_on,
                       h.name AS hospital_name,
                       c.name AS city_name,
                       COALESCE(v.name, v.email, 'Verified Staff') AS verified_by_display
                FROM donations d
                JOIN request_matches m ON m.id = d.match_id
                JOIN blood_requests r ON r.id = m.request_id
                JOIN hospitals h ON h.id = r.hospital_id
                JOIN cities c ON c.id = h.city_id
                LEFT JOIN users v ON v.id = d.verified_by
                WHERE m.donor_id = ?
                ORDER BY d.donated_on DESC, d.id DESC
                """, (rs, rowNum) -> new DonorDonationHistoryRow(
                rs.getLong("donation_id"),
                rs.getLong("match_id"),
                rs.getLong("request_id"),
                rs.getString("blood_group"),
                rs.getInt("units"),
                rs.getDate("donated_on").toLocalDate(),
                rs.getString("hospital_name"),
                rs.getString("city_name"),
                rs.getString("verified_by_display")), donorId);
    }

    /**
     * Query 5 (CEP section 7g): Audit trail lookup using LEFT JOIN users so SYSTEM-actor events
     * (where actor_user_id IS NULL) and deleted-user history remain visible alongside human actions.
     */
    public List<AuditActorRow> findAuditTrailWithActors(int limit) {
        int safeLimit = Math.max(1, limit);
        return jdbc.query("""
                SELECT a.id,
                       a.entity,
                       a.entity_id,
                       a.action,
                       a.old_value,
                       a.new_value,
                       a.actor_user_id,
                       COALESCE(u.name, u.email, 'SYSTEM') AS actor_display,
                       u.user_role AS actor_role,
                       a.ip_address,
                       a.occurred_at
                FROM audit_logs a
                LEFT JOIN users u ON u.id = a.actor_user_id
                ORDER BY a.occurred_at DESC, a.id DESC
                FETCH FIRST ? ROWS ONLY
                """, (rs, rowNum) -> new AuditActorRow(
                rs.getLong("id"),
                rs.getString("entity"),
                rs.getObject("entity_id", Long.class),
                rs.getString("action"),
                rs.getString("old_value"),
                rs.getString("new_value"),
                rs.getObject("actor_user_id", Long.class),
                rs.getString("actor_display"),
                rs.getString("actor_role"),
                rs.getString("ip_address"),
                rs.getObject("occurred_at", OffsetDateTime.class)
                        .atZoneSameInstant(clock.getZone())
                        .toOffsetDateTime()), safeLimit);
    }

    /**
     * Aggregate summary built directly on top of v_request_fulfilment grouped by blood group.
     */
    public List<BloodGroupFulfilmentAggregate> summarizeFulfilmentByBloodGroup() {
        return jdbc.query("""
                SELECT blood_group,
                       COUNT(*) AS request_count,
                       COALESCE(SUM(units_needed), 0) AS total_units_needed,
                       COALESCE(SUM(donated_units), 0) AS total_donated_units,
                       COUNT(CASE WHEN status = 'FULFILLED' THEN 1 END) AS fulfilled_request_count
                FROM v_request_fulfilment
                GROUP BY blood_group
                ORDER BY blood_group ASC
                """, (rs, rowNum) -> new BloodGroupFulfilmentAggregate(
                rs.getString("blood_group"),
                rs.getLong("request_count"),
                rs.getLong("total_units_needed"),
                rs.getLong("total_donated_units"),
                rs.getLong("fulfilled_request_count")));
    }

    private RequestFulfilmentSummary mapFulfilmentRow(java.sql.ResultSet rs) throws java.sql.SQLException {
        Date lastDonated = rs.getDate("last_donated_on");
        return new RequestFulfilmentSummary(
                rs.getLong("request_id"),
                rs.getLong("hospital_id"),
                rs.getString("hospital_name"),
                rs.getString("city_name"),
                rs.getString("blood_group"),
                rs.getString("urgency"),
                rs.getString("status"),
                rs.getInt("units_needed"),
                rs.getInt("units_fulfilled"),
                rs.getInt("donated_units"),
                rs.getInt("remaining_units"),
                rs.getBigDecimal("fulfilment_pct"),
                rs.getLong("total_matches"),
                rs.getLong("accepted_matches"),
                rs.getLong("completed_matches"),
                rs.getLong("donation_count"),
                lastDonated == null ? null : lastDonated.toLocalDate(),
                rs.getObject("created_at", OffsetDateTime.class)
                        .atZoneSameInstant(clock.getZone())
                        .toOffsetDateTime(),
                rs.getObject("expires_at", OffsetDateTime.class)
                        .atZoneSameInstant(clock.getZone())
                        .toOffsetDateTime());
    }

    public record RequestFulfilmentSummary(
            long requestId,
            long hospitalId,
            String hospitalName,
            String cityName,
            String bloodGroup,
            String urgency,
            String status,
            int unitsNeeded,
            int unitsFulfilled,
            int donatedUnits,
            int remainingUnits,
            BigDecimal fulfilmentPct,
            long totalMatches,
            long acceptedMatches,
            long completedMatches,
            long donationCount,
            LocalDate lastDonatedOn,
            OffsetDateTime createdAt,
            OffsetDateTime expiresAt) {
    }

    public record DonorDonationHistoryRow(
            long donationId,
            long matchId,
            long requestId,
            String bloodGroup,
            int units,
            LocalDate donatedOn,
            String hospitalName,
            String cityName,
            String verifiedByDisplay) {
    }

    public record AuditActorRow(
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

    public record BloodGroupFulfilmentAggregate(
            String bloodGroup,
            long requestCount,
            long totalUnitsNeeded,
            long totalDonatedUnits,
            long fulfilledRequestCount) {
    }
}
