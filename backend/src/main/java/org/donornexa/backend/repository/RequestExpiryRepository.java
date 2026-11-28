package org.donornexa.backend.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public class RequestExpiryRepository {
    private final JdbcTemplate jdbc;

    public RequestExpiryRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Long> findOverdueOpenRequestIds(OffsetDateTime asOf) {
        return jdbc.queryForList("""
                SELECT id
                FROM blood_requests
                WHERE status = 'OPEN' AND expires_at <= ?
                ORDER BY id
                """, Long.class, asOf);
    }

    public Optional<RequestState> lockRequest(long requestId) {
        List<RequestState> rows = jdbc.query("""
                SELECT id, status, expires_at
                FROM blood_requests
                WHERE id = ?
                FOR UPDATE
                """, (rs, rowNum) -> new RequestState(
                rs.getLong("id"),
                rs.getString("status"),
                rs.getObject("expires_at", OffsetDateTime.class)), requestId);
        return rows.stream().findFirst();
    }

    public List<Long> findPendingMatchIds(long requestId) {
        return jdbc.queryForList("""
                SELECT id
                FROM request_matches
                WHERE request_id = ? AND status = 'PENDING'
                ORDER BY id
                """, Long.class, requestId);
    }

    public int markRequestExpired(long requestId, OffsetDateTime updatedAt) {
        return jdbc.update("""
                UPDATE blood_requests
                SET status = 'EXPIRED', updated_at = ?
                WHERE id = ? AND status = 'OPEN'
                """, updatedAt, requestId);
    }

    public int markMatchNoResponse(long matchId) {
        return jdbc.update("""
                UPDATE request_matches
                SET status = 'NO_RESPONSE'
                WHERE id = ? AND status = 'PENDING'
                """, matchId);
    }

    public record RequestState(long id, String status, OffsetDateTime expiresAt) {
    }
}
