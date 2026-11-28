package org.donornexa.backend.repository;

import org.donornexa.backend.dto.CityResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Repository
public class AdminOperationsRepository {
    private final JdbcTemplate jdbc;

    public AdminOperationsRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<HospitalRecord> lockHospitalById(long hospitalId) {
        List<HospitalRecord> rows = jdbc.query("""
                SELECT id, user_id, verification_status, rejection_reason
                FROM hospitals
                WHERE id = ?
                FOR UPDATE
                """, (rs, rowNum) -> new HospitalRecord(
                rs.getLong("id"),
                rs.getLong("user_id"),
                rs.getString("verification_status"),
                rs.getString("rejection_reason")), hospitalId);
        return rows.stream().findFirst();
    }

    public Optional<HospitalRecord> lockHospitalByUserId(long userId) {
        List<HospitalRecord> rows = jdbc.query("""
                SELECT id, user_id, verification_status, rejection_reason
                FROM hospitals
                WHERE user_id = ?
                FOR UPDATE
                """, (rs, rowNum) -> new HospitalRecord(
                rs.getLong("id"),
                rs.getLong("user_id"),
                rs.getString("verification_status"),
                rs.getString("rejection_reason")), userId);
        return rows.stream().findFirst();
    }

    public void updateHospitalVerification(
            long hospitalId, String status, String rejectionReason, OffsetDateTime updatedAt) {
        jdbc.update("""
                UPDATE hospitals
                SET verification_status = ?, rejection_reason = ?, updated_at = ?
                WHERE id = ?
                """, status, rejectionReason, updatedAt, hospitalId);
    }

    public Optional<UserRecord> lockUser(long userId) {
        List<UserRecord> rows = jdbc.query("""
                SELECT id, user_role, active
                FROM users
                WHERE id = ?
                FOR UPDATE
                """, (rs, rowNum) -> new UserRecord(
                rs.getLong("id"),
                rs.getString("user_role"),
                rs.getBoolean("active")), userId);
        return rows.stream().findFirst();
    }

    public void updateUserActive(long userId, boolean active) {
        jdbc.update("UPDATE users SET active = ? WHERE id = ?", active, userId);
    }

    public Optional<Long> findDonorIdByUserId(long userId) {
        List<Long> rows = jdbc.query(
                "SELECT id FROM donors WHERE user_id = ?",
                (rs, rowNum) -> rs.getLong("id"),
                userId);
        return rows.stream().findFirst();
    }

    public List<Long> findDistinctActiveMatchRequestIdsForDonor(long donorId) {
        return jdbc.queryForList("""
                SELECT DISTINCT request_id
                FROM request_matches
                WHERE donor_id = ?
                  AND status IN ('PENDING', 'ACCEPTED')
                ORDER BY request_id ASC
                """, Long.class, donorId);
    }

    public void lockRequestRow(long requestId) {
        jdbc.query(
                "SELECT id FROM blood_requests WHERE id = ? FOR UPDATE",
                rs -> null,
                requestId);
    }

    public List<MatchState> findActiveMatchesForRequestAndDonor(long requestId, long donorId) {
        return jdbc.query("""
                SELECT id, status
                FROM request_matches
                WHERE request_id = ?
                  AND donor_id = ?
                  AND status IN ('PENDING', 'ACCEPTED')
                ORDER BY id ASC
                """, (rs, rowNum) -> new MatchState(rs.getLong("id"), rs.getString("status")),
                requestId, donorId);
    }

    public boolean hasDonationForMatch(long matchId) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM donations WHERE match_id = ?",
                Integer.class,
                matchId);
        return count != null && count > 0;
    }

    public int markMatchWithdrawn(long matchId, String expectedCurrentStatus) {
        return jdbc.update("""
                UPDATE request_matches
                SET status = 'WITHDRAWN'
                WHERE id = ? AND status = ?
                """, matchId, expectedCurrentStatus);
    }

    public List<Long> findOpenRequestIdsForHospital(long hospitalId) {
        return jdbc.queryForList("""
                SELECT id
                FROM blood_requests
                WHERE hospital_id = ?
                  AND status = 'OPEN'
                ORDER BY id ASC
                """, Long.class, hospitalId);
    }

    public int cancelOpenRequest(long requestId, OffsetDateTime updatedAt) {
        return jdbc.update("""
                UPDATE blood_requests
                SET status = 'CANCELLED', updated_at = ?
                WHERE id = ? AND status = 'OPEN'
                """, updatedAt, requestId);
    }

    public List<MatchState> findActiveMatchesForRequest(long requestId) {
        return jdbc.query("""
                SELECT id, status
                FROM request_matches
                WHERE request_id = ?
                  AND status IN ('PENDING', 'ACCEPTED')
                ORDER BY id ASC
                """, (rs, rowNum) -> new MatchState(rs.getLong("id"), rs.getString("status")),
                requestId);
    }

    public List<CityResponse> findAllCities() {
        return jdbc.query(
                "SELECT id, name, province FROM cities ORDER BY name ASC, id ASC",
                (rs, rowNum) -> new CityResponse(
                        rs.getLong("id"),
                        rs.getString("name"),
                        rs.getString("province")));
    }

    public Optional<CityResponse> findCityById(long cityId) {
        List<CityResponse> rows = jdbc.query(
                "SELECT id, name, province FROM cities WHERE id = ?",
                (rs, rowNum) -> new CityResponse(
                        rs.getLong("id"),
                        rs.getString("name"),
                        rs.getString("province")),
                cityId);
        return rows.stream().findFirst();
    }

    public boolean cityNameExists(String name, Long excludeId) {
        Integer count;
        if (excludeId == null) {
            count = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM cities WHERE LOWER(name) = LOWER(?)",
                    Integer.class,
                    name);
        } else {
            count = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM cities WHERE LOWER(name) = LOWER(?) AND id <> ?",
                    Integer.class,
                    name, excludeId);
        }
        return count != null && count > 0;
    }

    public long insertCity(String name, String province) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO cities(name, province) VALUES (?, ?)",
                    new String[]{"id"});
            statement.setString(1, name);
            if (province == null) {
                statement.setNull(2, Types.VARCHAR);
            } else {
                statement.setString(2, province);
            }
            return statement;
        }, keyHolder);
        return Objects.requireNonNull(keyHolder.getKey()).longValue();
    }

    public void updateCity(long cityId, String name, String province) {
        jdbc.update(
                "UPDATE cities SET name = ?, province = ? WHERE id = ?",
                name, province, cityId);
    }

    public boolean isCityInUse(long cityId) {
        Integer donors = jdbc.queryForObject("SELECT COUNT(*) FROM donors WHERE city_id = ?", Integer.class, cityId);
        if (donors != null && donors > 0) {
            return true;
        }
        Integer hospitals = jdbc.queryForObject("SELECT COUNT(*) FROM hospitals WHERE city_id = ?", Integer.class, cityId);
        return hospitals != null && hospitals > 0;
    }

    public void deleteCity(long cityId) {
        jdbc.update("DELETE FROM cities WHERE id = ?", cityId);
    }

    public record HospitalRecord(long id, long userId, String verificationStatus, String rejectionReason) {
    }

    public record UserRecord(long id, String role, boolean active) {
    }

    public record MatchState(long id, String status) {
    }
}
