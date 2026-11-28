package org.donornexa.backend.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public class HospitalRequestLifecycleRepository {
    private final JdbcTemplate jdbc;

    public HospitalRequestLifecycleRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<HospitalRow> lockHospitalByUserId(long userId) {
        List<HospitalRow> rows = jdbc.query("""
                SELECT id, verification_status, trust_score
                FROM hospitals
                WHERE user_id = ?
                FOR UPDATE
                """, (rs, rowNum) -> new HospitalRow(
                rs.getLong("id"),
                rs.getString("verification_status"),
                rs.getInt("trust_score")), userId);
        return rows.stream().findFirst();
    }

    public Optional<LockedRequest> lockRequest(long requestId) {
        List<LockedRequest> rows = jdbc.query("""
                SELECT id, hospital_id, units_needed, units_fulfilled, status, expires_at
                FROM blood_requests
                WHERE id = ?
                FOR UPDATE
                """, (rs, rowNum) -> new LockedRequest(
                rs.getLong("id"),
                rs.getLong("hospital_id"),
                rs.getInt("units_needed"),
                rs.getInt("units_fulfilled"),
                rs.getString("status"),
                rs.getObject("expires_at", OffsetDateTime.class).toInstant()), requestId);
        return rows.stream().findFirst();
    }

    public int sumCompletedDonationUnits(long requestId) {
        Integer sum = jdbc.queryForObject("""
                SELECT COALESCE(SUM(d.units), 0)
                FROM donations d
                JOIN request_matches m ON m.id = d.match_id
                WHERE m.request_id = ?
                """, Integer.class, requestId);
        return sum == null ? 0 : sum;
    }

    public int countAcceptedMatches(long requestId) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*)
                FROM request_matches
                WHERE request_id = ? AND status = 'ACCEPTED'
                """, Integer.class, requestId);
        return count == null ? 0 : count;
    }

    public List<Long> findPendingMatchIds(long requestId) {
        return jdbc.queryForList("""
                SELECT id
                FROM request_matches
                WHERE request_id = ? AND status = 'PENDING'
                ORDER BY id ASC
                """, Long.class, requestId);
    }

    public int markMatchWithdrawn(long matchId) {
        return jdbc.update("""
                UPDATE request_matches
                SET status = 'WITHDRAWN'
                WHERE id = ? AND status = 'PENDING'
                """, matchId);
    }

    public int updateRequestStatus(long requestId, String newStatus, OffsetDateTime updatedAt) {
        return jdbc.update("""
                UPDATE blood_requests
                SET status = ?, updated_at = ?
                WHERE id = ? AND status = 'OPEN'
                """, newStatus, updatedAt, requestId);
    }

    public void decrementHospitalTrustScore(long hospitalId, int penalty, OffsetDateTime updatedAt) {
        jdbc.update("""
                UPDATE hospitals
                SET trust_score = CASE
                        WHEN trust_score >= ? THEN trust_score - ?
                        ELSE 0
                    END,
                    updated_at = ?
                WHERE id = ?
                """, penalty, penalty, updatedAt, hospitalId);
    }

    public record HospitalRow(long id, String verificationStatus, int trustScore) {
    }

    public record LockedRequest(
            long id,
            long hospitalId,
            int unitsNeeded,
            int unitsFulfilled,
            String status,
            Instant expiresAt) {
    }
}
