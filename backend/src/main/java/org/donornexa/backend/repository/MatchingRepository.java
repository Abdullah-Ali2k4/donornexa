package org.donornexa.backend.repository;

import org.donornexa.backend.entity.BloodGroup;
import org.donornexa.backend.exception.ResourceNotFoundException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Repository
public class MatchingRepository {
    private final JdbcTemplate jdbc;

    public MatchingRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public RequestContext lockRequest(long requestId) {
        List<RequestRow> rows = jdbc.query("""
                SELECT id, hospital_id, blood_group, urgency, status, expires_at
                FROM blood_requests
                WHERE id = ?
                FOR UPDATE
                """, (rs, rowNum) -> new RequestRow(
                rs.getLong("id"),
                rs.getLong("hospital_id"),
                rs.getString("blood_group"),
                rs.getString("urgency"),
                rs.getString("status"),
                rs.getObject("expires_at", java.time.OffsetDateTime.class).toInstant()), requestId);

        RequestRow request = rows.stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Blood request not found: " + requestId));
        Long cityId = jdbc.queryForObject(
                "SELECT city_id FROM hospitals WHERE id = ?", Long.class, request.hospitalId());
        return new RequestContext(request.id(), BloodGroup.fromValue(request.bloodGroup()),
                request.urgency(), request.status(), request.expiresAt(), cityId);
    }

    public List<Long> findCompatibleDonorIds(BloodGroup recipientGroup) {
        return jdbc.query("""
                SELECT d.id
                FROM donors d
                JOIN blood_compatibility c ON c.donor_group = d.blood_group
                WHERE c.recipient_group = ?
                ORDER BY d.id
                """, (rs, rowNum) -> rs.getLong("id"), recipientGroup.value());
    }

    public Map<Long, ResponseHistory> loadResponseHistory(Collection<Long> donorIds) {
        if (donorIds.isEmpty()) {
            return Map.of();
        }
        String placeholders = String.join(",", donorIds.stream().map(ignored -> "?").toList());
        Object[] parameters = donorIds.toArray();
        Map<Long, ResponseHistory> history = new HashMap<>();
        jdbc.query("""
                SELECT donor_id,
                       SUM(CASE WHEN status IN ('ACCEPTED', 'DECLINED', 'COMPLETED') THEN 1 ELSE 0 END) AS responses,
                       SUM(CASE WHEN status = 'NO_RESPONSE' THEN 1 ELSE 0 END) AS no_responses
                FROM request_matches
                WHERE donor_id IN (%s)
                GROUP BY donor_id
                """.formatted(placeholders), rs -> {
                    history.put(rs.getLong("donor_id"),
                            new ResponseHistory(rs.getLong("responses"), rs.getLong("no_responses")));
                }, parameters);
        return history;
    }

    public List<MatchScore> findExistingMatches(long requestId) {
        return jdbc.query("""
                SELECT donor_id, score
                FROM request_matches
                WHERE request_id = ?
                ORDER BY score DESC, donor_id ASC
                """, (rs, rowNum) -> new MatchScore(rs.getLong("donor_id"), rs.getBigDecimal("score")), requestId);
    }

    public long insertPendingMatch(long requestId, long donorId, BigDecimal score) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO request_matches(request_id, donor_id, score, status) VALUES (?, ?, ?, 'PENDING')",
                    Statement.RETURN_GENERATED_KEYS);
            statement.setLong(1, requestId);
            statement.setLong(2, donorId);
            statement.setBigDecimal(3, score);
            return statement;
        }, keyHolder);
        Number id = Objects.requireNonNull(keyHolder.getKey(), "Database did not return the match ID");
        return id.longValue();
    }

    public void insertNotification(long userId, long requestId) {
        jdbc.update("INSERT INTO notifications(user_id, message, is_read) VALUES (?, ?, FALSE)",
                userId, "A compatible blood request is available (request #%d).".formatted(requestId));
    }

    private record RequestRow(long id, long hospitalId, String bloodGroup, String urgency,
                              String status, Instant expiresAt) {
    }

    public record RequestContext(long id, BloodGroup recipientGroup, String urgency,
                                 String status, Instant expiresAt, long hospitalCityId) {
    }

    public record ResponseHistory(long responses, long noResponses) {
    }

    public record MatchScore(long donorId, BigDecimal score) {
    }
}
