package org.donornexa.backend.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public class ContactRevealRepository {
    private final JdbcTemplate jdbc;

    public ContactRevealRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<HospitalContext> findHospitalByUserId(long userId) {
        List<HospitalContext> rows = jdbc.query(
                "SELECT id, verification_status FROM hospitals WHERE user_id = ?",
                (rs, rowNum) -> new HospitalContext(rs.getLong("id"), rs.getString("verification_status")),
                userId);
        return rows.stream().findFirst();
    }

    public Optional<Long> findRequestHospitalId(long requestId) {
        List<Long> rows = jdbc.query(
                "SELECT hospital_id FROM blood_requests WHERE id = ?",
                (rs, rowNum) -> rs.getLong("hospital_id"),
                requestId);
        return rows.stream().findFirst();
    }

    public List<MatchedDonorRow> findMatchesForRequest(long requestId) {
        return jdbc.query("""
                SELECT m.id AS match_id,
                       m.request_id,
                       m.donor_id,
                       d.blood_group,
                       c.name AS city_name,
                       d.phone,
                       m.score,
                       m.status,
                       m.responded_at,
                       m.decline_reason
                FROM request_matches m
                JOIN donors d ON d.id = m.donor_id
                JOIN cities c ON c.id = d.city_id
                WHERE m.request_id = ?
                ORDER BY m.score DESC, m.donor_id ASC
                """, (rs, rowNum) -> new MatchedDonorRow(
                rs.getLong("match_id"),
                rs.getLong("request_id"),
                rs.getLong("donor_id"),
                rs.getString("blood_group"),
                rs.getString("city_name"),
                rs.getString("phone"),
                rs.getBigDecimal("score"),
                rs.getString("status"),
                rs.getObject("responded_at", OffsetDateTime.class),
                rs.getString("decline_reason")), requestId);
    }

    public Optional<RevealTarget> findRevealTarget(long requestId, long matchId) {
        List<RevealTarget> rows = jdbc.query("""
                SELECT m.id AS match_id,
                       m.request_id,
                       r.hospital_id,
                       m.donor_id,
                       m.status,
                       u.active AS donor_active,
                       u.name,
                       d.phone,
                       u.email,
                       d.blood_group,
                       c.name AS city_name
                FROM request_matches m
                JOIN blood_requests r ON r.id = m.request_id
                JOIN donors d ON d.id = m.donor_id
                JOIN users u ON u.id = d.user_id
                JOIN cities c ON c.id = d.city_id
                WHERE m.id = ? AND m.request_id = ?
                """, (rs, rowNum) -> new RevealTarget(
                rs.getLong("match_id"),
                rs.getLong("request_id"),
                rs.getLong("hospital_id"),
                rs.getLong("donor_id"),
                rs.getString("status"),
                rs.getBoolean("donor_active"),
                rs.getString("name"),
                rs.getString("phone"),
                rs.getString("email"),
                rs.getString("blood_group"),
                rs.getString("city_name")), matchId, requestId);
        return rows.stream().findFirst();
    }

    public record HospitalContext(long id, String verificationStatus) {
    }

    public record MatchedDonorRow(long matchId, long requestId, long donorId, String bloodGroup,
                                  String cityName, String rawPhone, BigDecimal score, String status,
                                  OffsetDateTime respondedAt, String declineReason) {
    }

    public record RevealTarget(long matchId, long requestId, long hospitalId, long donorId, String status,
                               boolean donorActive, String name, String rawPhone, String email,
                               String bloodGroup, String cityName) {
    }
}
