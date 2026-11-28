package org.donornexa.backend.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public class MatchResponseRepository {
    private final JdbcTemplate jdbc;

    public MatchResponseRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<LockedRequest> lockRequest(long requestId) {
        List<LockedRequest> rows = jdbc.query("""
                SELECT id, status, units_needed, expires_at
                FROM blood_requests
                WHERE id = ?
                FOR UPDATE
                """, (rs, rowNum) -> new LockedRequest(
                rs.getLong("id"),
                rs.getString("status"),
                rs.getInt("units_needed"),
                rs.getObject("expires_at", OffsetDateTime.class).toInstant()), requestId);
        return rows.stream().findFirst();
    }

    public Optional<Long> findDonorIdByUserId(long userId) {
        List<Long> rows = jdbc.query(
                "SELECT id FROM donors WHERE user_id = ?",
                (rs, rowNum) -> rs.getLong("id"),
                userId);
        return rows.stream().findFirst();
    }

    public Optional<MatchRecord> findMatch(long requestId, long donorId) {
        List<MatchRecord> rows = jdbc.query("""
                SELECT id, request_id, donor_id, status, responded_at, decline_reason
                FROM request_matches
                WHERE request_id = ? AND donor_id = ?
                """, (rs, rowNum) -> new MatchRecord(
                rs.getLong("id"),
                rs.getLong("request_id"),
                rs.getLong("donor_id"),
                rs.getString("status"),
                rs.getObject("responded_at", OffsetDateTime.class),
                rs.getString("decline_reason")), requestId, donorId);
        return rows.stream().findFirst();
    }

    public int countAcceptedMatches(long requestId) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*)
                FROM request_matches
                WHERE request_id = ? AND status = 'ACCEPTED'
                """, Integer.class, requestId);
        return count == null ? 0 : count;
    }

    public int sumCompletedDonationUnits(long requestId) {
        Integer units = jdbc.queryForObject("""
                SELECT COALESCE(SUM(d.units), 0)
                FROM donations d
                JOIN request_matches m ON m.id = d.match_id
                WHERE m.request_id = ?
                """, Integer.class, requestId);
        return units == null ? 0 : units;
    }

    public int markAccepted(long matchId, OffsetDateTime respondedAt) {
        return jdbc.update("""
                UPDATE request_matches
                SET status = 'ACCEPTED', responded_at = ?
                WHERE id = ? AND status = 'PENDING'
                """, respondedAt, matchId);
    }

    public int markDeclined(long matchId, String declineReason, OffsetDateTime respondedAt) {
        return jdbc.update("""
                UPDATE request_matches
                SET status = 'DECLINED', decline_reason = ?, responded_at = ?
                WHERE id = ? AND status = 'PENDING'
                """, declineReason, respondedAt, matchId);
    }

    public record LockedRequest(long id, String status, int unitsNeeded, Instant expiresAt) {
    }

    public record MatchRecord(long id, long requestId, long donorId, String status,
                              OffsetDateTime respondedAt, String declineReason) {
    }
}
