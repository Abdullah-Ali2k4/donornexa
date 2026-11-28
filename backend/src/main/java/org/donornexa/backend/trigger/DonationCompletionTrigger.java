package org.donornexa.backend.trigger;

import org.h2.tools.TriggerAdapter;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * H2 AFTER INSERT trigger on donations that maintains donors.last_donation_date
 * within the caller's transaction, advancing it only when the new donation date
 * is strictly later than the stored value.
 */
public class DonationCompletionTrigger extends TriggerAdapter {

    @Override
    public void fire(Connection conn, ResultSet oldRow, ResultSet newRow) throws SQLException {
        if (newRow == null) {
            return;
        }
        long matchId = newRow.getLong("match_id");
        Date donatedOn = newRow.getDate("donated_on");
        if (donatedOn == null) {
            return;
        }
        try (PreparedStatement update = conn.prepareStatement("""
                UPDATE donors
                SET last_donation_date = CASE
                        WHEN last_donation_date IS NULL OR last_donation_date < ? THEN ?
                        ELSE last_donation_date
                    END,
                    updated_at = CURRENT_TIMESTAMP
                WHERE id = (SELECT donor_id FROM request_matches WHERE id = ?)
                """)) {
            update.setDate(1, donatedOn);
            update.setDate(2, donatedOn);
            update.setLong(3, matchId);
            update.executeUpdate();
        }
    }
}
