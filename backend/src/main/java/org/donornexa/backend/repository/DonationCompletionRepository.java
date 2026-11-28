package org.donornexa.backend.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.sql.PreparedStatement;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Repository
public class DonationCompletionRepository {
    private final JdbcTemplate jdbc;

    public DonationCompletionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<HospitalRow> lockHospitalByUserId(long userId) {
        List<HospitalRow> rows = jdbc.query(
                "SELECT id, verification_status FROM hospitals WHERE user_id = ? FOR UPDATE",
                (rs, rowNum) -> new HospitalRow(rs.getLong("id"), rs.getString("verification_status")),
                userId);
        return rows.stream().findFirst();
    }

    public Optional<LockedRequest> lockRequest(long requestId) {
        List<LockedRequest> rows = jdbc.query("""
                SELECT id, hospital_id, blood_group, units_needed, units_fulfilled, status
                FROM blood_requests
                WHERE id = ?
                FOR UPDATE
                """, (rs, rowNum) -> new LockedRequest(
                rs.getLong("id"),
                rs.getLong("hospital_id"),
                rs.getString("blood_group"),
                rs.getInt("units_needed"),
                rs.getInt("units_fulfilled"),
                rs.getString("status")), requestId);
        return rows.stream().findFirst();
    }

    public Optional<MatchRow> findMatchForRequest(long matchId, long requestId) {
        List<MatchRow> rows = jdbc.query("""
                SELECT id, request_id, donor_id, status
                FROM request_matches
                WHERE id = ? AND request_id = ?
                """, (rs, rowNum) -> new MatchRow(
                rs.getLong("id"),
                rs.getLong("request_id"),
                rs.getLong("donor_id"),
                rs.getString("status")), matchId, requestId);
        return rows.stream().findFirst();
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

    public int markMatchCompleted(long matchId) {
        return jdbc.update("""
                UPDATE request_matches
                SET status = 'COMPLETED'
                WHERE id = ? AND status = 'ACCEPTED'
                """, matchId);
    }

    public long insertDonation(long matchId, int units, LocalDate donatedOn, long verifiedByUserId) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement("""
                    INSERT INTO donations (match_id, units, donated_on, verified_by)
                    VALUES (?, ?, ?, ?)
                    """, new String[]{"id"});
            statement.setLong(1, matchId);
            statement.setInt(2, units);
            statement.setDate(3, Date.valueOf(donatedOn));
            statement.setLong(4, verifiedByUserId);
            return statement;
        }, keyHolder);
        Number id = Objects.requireNonNull(keyHolder.getKey(), "Database did not return donation ID");
        return id.longValue();
    }

    public Optional<Integer> lockInventoryUnits(long hospitalId, String bloodGroup) {
        List<Integer> rows = jdbc.query("""
                SELECT units_available
                FROM blood_inventory
                WHERE hospital_id = ? AND blood_group = ?
                FOR UPDATE
                """, (rs, rowNum) -> rs.getInt("units_available"), hospitalId, bloodGroup);
        return rows.stream().findFirst();
    }

    public void insertInventory(long hospitalId, String bloodGroup, int unitsAvailable, OffsetDateTime now) {
        jdbc.update("""
                INSERT INTO blood_inventory (hospital_id, blood_group, units_available, updated_at)
                VALUES (?, ?, ?, ?)
                """, hospitalId, bloodGroup, unitsAvailable, now);
    }

    public void updateInventory(long hospitalId, String bloodGroup, int unitsAvailable, OffsetDateTime now) {
        jdbc.update("""
                UPDATE blood_inventory
                SET units_available = ?, updated_at = ?
                WHERE hospital_id = ? AND blood_group = ?
                """, unitsAvailable, now, hospitalId, bloodGroup);
    }

    public void updateRequestProgress(long requestId, int unitsFulfilled, String status, OffsetDateTime now) {
        jdbc.update("""
                UPDATE blood_requests
                SET units_fulfilled = ?, status = ?, updated_at = ?
                WHERE id = ?
                """, unitsFulfilled, status, now, requestId);
    }

    public record HospitalRow(long id, String verificationStatus) {
    }

    public record LockedRequest(long id, long hospitalId, String bloodGroup,
                                int unitsNeeded, int unitsFulfilled, String status) {
    }

    public record MatchRow(long id, long requestId, long donorId, String status) {
    }
}
