package org.donornexa.backend.repository;

import org.donornexa.backend.dto.DonationHistoryItem;
import org.donornexa.backend.dto.DonorMatchResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;

@Repository
public class DonorHistoryRepository {
    private final JdbcTemplate jdbc;

    public DonorHistoryRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<DonationHistoryItem> findCompletedByUserId(long userId) {
        return jdbc.query("""
                SELECT d.id AS donation_id,
                       br.id AS request_id,
                       d.donated_on,
                       d.units,
                       br.blood_group,
                       h.id AS hospital_id,
                       h.name AS hospital_name
                FROM donations d
                JOIN request_matches rm ON rm.id = d.match_id
                JOIN blood_requests br ON br.id = rm.request_id
                JOIN hospitals h ON h.id = br.hospital_id
                JOIN donors donor ON donor.id = rm.donor_id
                WHERE donor.user_id = ? AND rm.status = 'COMPLETED'
                ORDER BY d.donated_on DESC, d.id DESC
                """, (rs, rowNum) -> new DonationHistoryItem(
                rs.getLong("donation_id"),
                rs.getLong("request_id"),
                rs.getDate("donated_on").toLocalDate(),
                rs.getInt("units"),
                rs.getString("blood_group"),
                rs.getLong("hospital_id"),
                rs.getString("hospital_name")), userId);
    }

    public List<DonorMatchResponse> findMatchesByUserId(long userId) {
        return jdbc.query("""
                SELECT rm.id AS match_id,
                       br.id AS request_id,
                       h.name AS hospital_name,
                       c.name AS city_name,
                       br.blood_group,
                       br.units_needed,
                       br.units_fulfilled,
                       br.urgency,
                       br.status AS request_status,
                       br.expires_at,
                       br.ward,
                       br.notes,
                       rm.score,
                       rm.status AS match_status,
                       rm.responded_at,
                       rm.decline_reason
                FROM request_matches rm
                JOIN donors donor ON donor.id = rm.donor_id
                JOIN blood_requests br ON br.id = rm.request_id
                JOIN hospitals h ON h.id = br.hospital_id
                JOIN cities c ON c.id = h.city_id
                WHERE donor.user_id = ?
                ORDER BY CASE rm.status
                             WHEN 'PENDING' THEN 0
                             WHEN 'ACCEPTED' THEN 1
                             ELSE 2
                         END,
                         br.expires_at ASC,
                         rm.id DESC
                """, (rs, rowNum) -> new DonorMatchResponse(
                rs.getLong("match_id"),
                rs.getLong("request_id"),
                rs.getString("hospital_name"),
                rs.getString("city_name"),
                rs.getString("blood_group"),
                rs.getInt("units_needed"),
                rs.getInt("units_fulfilled"),
                rs.getString("urgency"),
                rs.getString("request_status"),
                rs.getObject("expires_at", OffsetDateTime.class),
                rs.getString("ward"),
                rs.getString("notes"),
                rs.getBigDecimal("score"),
                rs.getString("match_status"),
                rs.getObject("responded_at", OffsetDateTime.class),
                rs.getString("decline_reason")), userId);
    }
}
