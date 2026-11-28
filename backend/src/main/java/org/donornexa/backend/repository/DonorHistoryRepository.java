package org.donornexa.backend.repository;

import org.donornexa.backend.dto.DonationHistoryItem;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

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
}
