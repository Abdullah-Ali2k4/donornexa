package org.donornexa.backend.repository;

import org.donornexa.backend.entity.BloodGroup;
import org.donornexa.backend.entity.Urgency;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Repository
public class BloodRequestRepository {
    private final JdbcTemplate jdbc;

    public BloodRequestRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<HospitalRow> lockHospitalByUserId(long userId) {
        List<HospitalRow> rows = jdbc.query("""
                SELECT id, name, verification_status
                FROM hospitals
                WHERE user_id = ?
                FOR UPDATE
                """, (rs, rowNum) -> new HospitalRow(
                rs.getLong("id"),
                rs.getString("name"),
                rs.getString("verification_status")), userId);
        return rows.stream().findFirst();
    }

    public Optional<HospitalRow> findHospitalByUserId(long userId) {
        List<HospitalRow> rows = jdbc.query("""
                SELECT id, name, verification_status
                FROM hospitals
                WHERE user_id = ?
                """, (rs, rowNum) -> new HospitalRow(
                rs.getLong("id"),
                rs.getString("name"),
                rs.getString("verification_status")), userId);
        return rows.stream().findFirst();
    }

    public int countOpenCriticalRequests(long hospitalId) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*)
                FROM blood_requests
                WHERE hospital_id = ?
                  AND status = 'OPEN'
                  AND urgency = 'CRITICAL'
                """, Integer.class, hospitalId);
        return count == null ? 0 : count;
    }

    public long insertOpenRequest(long hospitalId, BloodGroup bloodGroup, int unitsNeeded, Urgency urgency,
                                  OffsetDateTime requiredBy, String ward, String notes, OffsetDateTime now) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement("""
                    INSERT INTO blood_requests
                        (hospital_id, blood_group, units_needed, units_fulfilled, urgency, status,
                         expires_at, ward, notes, created_at, updated_at)
                    VALUES (?, ?, ?, 0, ?, 'OPEN', ?, ?, ?, ?, ?)
                    """, new String[]{"id"});
            statement.setLong(1, hospitalId);
            statement.setString(2, bloodGroup.value());
            statement.setInt(3, unitsNeeded);
            statement.setString(4, urgency.name());
            statement.setObject(5, requiredBy);
            statement.setString(6, ward);
            statement.setString(7, notes);
            statement.setObject(8, now);
            statement.setObject(9, now);
            return statement;
        }, keyHolder);
        Number id = Objects.requireNonNull(keyHolder.getKey(), "Database did not return blood request ID");
        return id.longValue();
    }

    public List<BloodRequestRow> findByHospitalId(long hospitalId) {
        return jdbc.query("""
                SELECT r.id, r.hospital_id, h.name AS hospital_name, r.blood_group,
                       r.units_needed, r.units_fulfilled, r.urgency, r.status,
                       r.expires_at, r.ward, r.notes, r.created_at,
                       (SELECT COUNT(*) FROM request_matches m WHERE m.request_id = r.id) AS matched_count
                FROM blood_requests r
                JOIN hospitals h ON h.id = r.hospital_id
                WHERE r.hospital_id = ?
                ORDER BY r.created_at DESC, r.id DESC
                """, (rs, rowNum) -> mapRow(rs), hospitalId);
    }

    public Optional<BloodRequestRow> findByIdAndHospitalId(long requestId, long hospitalId) {
        List<BloodRequestRow> rows = jdbc.query("""
                SELECT r.id, r.hospital_id, h.name AS hospital_name, r.blood_group,
                       r.units_needed, r.units_fulfilled, r.urgency, r.status,
                       r.expires_at, r.ward, r.notes, r.created_at,
                       (SELECT COUNT(*) FROM request_matches m WHERE m.request_id = r.id) AS matched_count
                FROM blood_requests r
                JOIN hospitals h ON h.id = r.hospital_id
                WHERE r.id = ? AND r.hospital_id = ?
                """, (rs, rowNum) -> mapRow(rs), requestId, hospitalId);
        return rows.stream().findFirst();
    }

    private BloodRequestRow mapRow(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new BloodRequestRow(
                rs.getLong("id"),
                rs.getLong("hospital_id"),
                rs.getString("hospital_name"),
                BloodGroup.fromValue(rs.getString("blood_group")),
                rs.getInt("units_needed"),
                rs.getInt("units_fulfilled"),
                Urgency.valueOf(rs.getString("urgency")),
                rs.getString("status"),
                rs.getObject("expires_at", OffsetDateTime.class),
                rs.getString("ward"),
                rs.getString("notes"),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getInt("matched_count"));
    }

    public record HospitalRow(long id, String name, String verificationStatus) {
    }

    public record BloodRequestRow(
            long id,
            long hospitalId,
            String hospitalName,
            BloodGroup bloodGroup,
            int unitsNeeded,
            int unitsFulfilled,
            Urgency urgency,
            String status,
            OffsetDateTime requiredBy,
            String ward,
            String notes,
            OffsetDateTime createdAt,
            int matchedDonorCount) {
    }
}
