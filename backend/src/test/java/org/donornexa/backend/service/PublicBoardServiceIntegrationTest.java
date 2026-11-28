package org.donornexa.backend.service;

import org.donornexa.backend.dto.PublicEmergencyResponse;
import org.donornexa.backend.dto.PublicStatsResponse;
import org.donornexa.backend.entity.BloodGroup;
import org.donornexa.backend.entity.Urgency;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:public-board-service;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE"
})
@Import(PublicBoardServiceIntegrationTest.TestConfig.class)
class PublicBoardServiceIntegrationTest {
    private static final ZoneId KARACHI = ZoneId.of("Asia/Karachi");
    private static final Instant NOW = Instant.parse("2026-06-15T12:00:00Z");

    @TestConfiguration
    static class TestConfig {
        @Bean
        @Primary
        Clock publicBoardClock() {
            return Clock.fixed(NOW, KARACHI);
        }
    }

    @Autowired private PublicBoardService service;
    @Autowired private JdbcTemplate jdbc;

    @BeforeEach
    void resetFixtures() {
        jdbc.update("DELETE FROM audit_logs");
        jdbc.update("DELETE FROM notifications");
        jdbc.update("DELETE FROM donations");
        jdbc.update("DELETE FROM request_matches");
        jdbc.update("DELETE FROM blood_requests");
        jdbc.update("DELETE FROM blood_inventory");
        jdbc.update("DELETE FROM hospitals");
        jdbc.update("DELETE FROM donors");
        jdbc.update("DELETE FROM users");

        // Verified and unverified hospitals
        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,active) VALUES (10,'h1@test','h','HOSPITAL',TRUE)");
        jdbc.update("""
                INSERT INTO hospitals(id,user_id,city_id,name,phone,verification_status)
                SELECT 11, 10, id, 'Lahore General', '03001111111', 'VERIFIED' FROM cities WHERE name='Lahore'
                """);
        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,active) VALUES (12,'h2@test','h','HOSPITAL',TRUE)");
        jdbc.update("""
                INSERT INTO hospitals(id,user_id,city_id,name,phone,verification_status)
                SELECT 13, 12, id, 'Pending Hospital', '03002222222', 'PENDING' FROM cities WHERE name='Karachi'
                """);

        // Donors: 2 active (1 unavailable), 1 inactive/blocked
        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,active) VALUES (20,'d1@test','h','DONOR',TRUE)");
        jdbc.update("""
                INSERT INTO donors(id,user_id,blood_group,city_id,weight_kg,date_of_birth,available)
                SELECT 21, 20, 'O-', id, 70, ?, TRUE FROM cities WHERE name='Lahore'
                """, LocalDate.of(1996, 1, 1));

        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,active) VALUES (22,'d2@test','h','DONOR',TRUE)");
        jdbc.update("""
                INSERT INTO donors(id,user_id,blood_group,city_id,weight_kg,date_of_birth,available)
                SELECT 23, 22, 'A+', id, 68, ?, FALSE FROM cities WHERE name='Karachi'
                """, LocalDate.of(1995, 5, 5));

        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,active) VALUES (24,'d3@test','h','DONOR',FALSE)");
        jdbc.update("""
                INSERT INTO donors(id,user_id,blood_group,city_id,weight_kg,date_of_birth,available)
                SELECT 25, 24, 'B+', id, 72, ?, TRUE FROM cities WHERE name='Lahore'
                """, LocalDate.of(1994, 3, 3));
    }

    @Test
    void statsExcludeExpiredUnsweptRequestsBlockedDonorsAndUncompletedReservations() {
        OffsetDateTime futureLater = OffsetDateTime.ofInstant(NOW.plusSeconds(7200), KARACHI);
        OffsetDateTime futureEarlier = OffsetDateTime.ofInstant(NOW.plusSeconds(3600), KARACHI);
        OffsetDateTime past = OffsetDateTime.ofInstant(NOW.minusSeconds(60), KARACHI);

        // Active verified request (counts)
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,units_fulfilled,urgency,status,expires_at)
                VALUES (100,11,'A+',2,0,'URGENT','OPEN',?)
                """, futureLater);
        // Active critical verified request (counts)
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,units_fulfilled,urgency,status,expires_at)
                VALUES (101,11,'O-',1,0,'CRITICAL','OPEN',?)
                """, futureEarlier);
        // Expired-but-unswept OPEN request (must NOT count)
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,units_fulfilled,urgency,status,expires_at)
                VALUES (102,11,'B+',1,0,'CRITICAL','OPEN',?)
                """, past);
        // Unverified hospital OPEN request (must NOT count)
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,units_fulfilled,urgency,status,expires_at)
                VALUES (103,13,'AB+',1,0,'CRITICAL','OPEN',?)
                """, futureEarlier);
        // Accepted reservation on request 100 without completed donation (must NOT count as fulfilled)
        jdbc.update("""
                INSERT INTO request_matches(id,request_id,donor_id,score,status,responded_at)
                VALUES (200,100,21,90.00,'ACCEPTED',?)
                """, OffsetDateTime.ofInstant(NOW.minusSeconds(120), KARACHI));

        PublicStatsResponse beforeDonation = service.getStats();
        assertEquals(2L, beforeDonation.activeRequests());
        assertEquals(2L, beforeDonation.registeredDonors());
        assertEquals(0L, beforeDonation.unitsFulfilled());
        assertEquals(OffsetDateTime.ofInstant(NOW, KARACHI), beforeDonation.serverNow());

        // Complete a donation on a fulfilled request (2 units)
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,units_fulfilled,urgency,status,expires_at)
                VALUES (104,11,'A+',2,2,'NORMAL','FULFILLED',?)
                """, futureLater);
        jdbc.update("""
                INSERT INTO request_matches(id,request_id,donor_id,score,status,responded_at)
                VALUES (201,104,23,80.00,'COMPLETED',?)
                """, OffsetDateTime.ofInstant(NOW.minusSeconds(300), KARACHI));
        jdbc.update("INSERT INTO donations(id,match_id,units,donated_on,verified_by) VALUES (300,201,2,?,10)",
                LocalDate.of(2026, 6, 15));

        PublicStatsResponse afterDonation = service.getStats();
        assertEquals(2L, afterDonation.activeRequests());
        assertEquals(2L, afterDonation.registeredDonors());
        assertEquals(2L, afterDonation.unitsFulfilled());
    }

    @Test
    void emergenciesOrderByUrgencyThenDeadlineAndNormalizeOffsetToKarachi() {
        // Store one row in UTC (+00:00) to confirm normalization to Asia/Karachi (+05:00)
        OffsetDateTime utcPlus3h = OffsetDateTime.ofInstant(NOW.plusSeconds(10800), ZoneOffset.UTC);
        OffsetDateTime karachiPlus2h = OffsetDateTime.ofInstant(NOW.plusSeconds(7200), KARACHI);
        OffsetDateTime karachiPlus1h = OffsetDateTime.ofInstant(NOW.plusSeconds(3600), KARACHI);

        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,units_fulfilled,urgency,status,expires_at,created_at)
                VALUES (100,11,'A+',2,0,'NORMAL','OPEN',?,?)
                """, karachiPlus1h, OffsetDateTime.ofInstant(NOW.minusSeconds(600), KARACHI));
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,units_fulfilled,urgency,status,expires_at,created_at)
                VALUES (101,11,'B+',1,0,'URGENT','OPEN',?,?)
                """, utcPlus3h, OffsetDateTime.ofInstant(NOW.minusSeconds(500), KARACHI));
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,units_fulfilled,urgency,status,expires_at,created_at)
                VALUES (102,11,'O-',3,0,'CRITICAL','OPEN',?,?)
                """, karachiPlus2h, OffsetDateTime.ofInstant(NOW.minusSeconds(400), KARACHI));

        List<PublicEmergencyResponse> emergencies = service.getActiveEmergencies();
        assertEquals(3, emergencies.size());
        assertEquals(Urgency.CRITICAL, emergencies.get(0).urgency());
        assertEquals(BloodGroup.O_NEGATIVE, emergencies.get(0).bloodGroup());
        assertEquals("Lahore", emergencies.get(0).city());

        assertEquals(Urgency.URGENT, emergencies.get(1).urgency());
        assertEquals(ZoneOffset.of("+05:00"), emergencies.get(1).requiredBy().getOffset());
        assertEquals(utcPlus3h.toInstant(), emergencies.get(1).requiredBy().toInstant());

        assertEquals(Urgency.NORMAL, emergencies.get(2).urgency());
    }
}
