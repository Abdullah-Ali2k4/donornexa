package org.donornexa.backend.service;

import org.donornexa.backend.dto.RevealedContactResponse;
import org.donornexa.backend.exception.BusinessRuleException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:contact-reveal-service;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE"
})
@Import(ContactRevealServiceIntegrationTest.TestConfig.class)
class ContactRevealServiceIntegrationTest {
    private static final Instant NOW = Instant.parse("2026-06-15T12:00:00Z");
    private static final long HOSPITAL_USER_ID = 50;
    private static final long HOSPITAL_ID = 51;
    private static final long DONOR_USER_ID = 1001;
    private static final long DONOR_ID = 201;
    private static final long REQUEST_ID = 301;
    private static final long OTHER_REQUEST_ID = 302;

    @TestConfiguration
    static class TestConfig {
        @Bean
        AtomicBoolean failAuditWrite() {
            return new AtomicBoolean(false);
        }

        @Bean
        @Primary
        AuditService failableAuditService(JdbcTemplate jdbc, Clock clock, AtomicBoolean failAuditWrite) {
            return new AuditService(jdbc, clock) {
                @Override
                public void record(String entityType, Long entityId, String action,
                                   String oldStatus, String newStatus, Long actorUserId, String ipAddress) {
                    if (failAuditWrite.get()) {
                        throw new DataAccessResourceFailureException("Simulated audit failure");
                    }
                    super.record(entityType, entityId, action, oldStatus, newStatus, actorUserId, ipAddress);
                }
            };
        }
    }

    @Autowired private ContactRevealService service;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private AtomicBoolean failAuditWrite;

    @BeforeEach
    void resetFixtures() {
        failAuditWrite.set(false);
        jdbc.update("DELETE FROM audit_logs");
        jdbc.update("DELETE FROM notifications");
        jdbc.update("DELETE FROM donations");
        jdbc.update("DELETE FROM request_matches");
        jdbc.update("DELETE FROM blood_requests");
        jdbc.update("DELETE FROM blood_inventory");
        jdbc.update("DELETE FROM hospitals");
        jdbc.update("DELETE FROM donors");
        jdbc.update("DELETE FROM users");

        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,name,active) VALUES (?,?,?,?,?,TRUE)",
                HOSPITAL_USER_ID, "hospital@example.test", "hash", "HOSPITAL", "City Hospital");
        jdbc.update("""
                INSERT INTO hospitals(id,user_id,city_id,name,phone,verification_status)
                SELECT ?, ?, id, 'City Hospital', '03001112222', 'VERIFIED' FROM cities WHERE name='Lahore'
                """, HOSPITAL_ID, HOSPITAL_USER_ID);
        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,name,active) VALUES (?,?,?,?,?,TRUE)",
                DONOR_USER_ID, "donor@example.test", "hash", "DONOR", "Ali Khan");
        jdbc.update("""
                INSERT INTO donors(id,user_id,blood_group,city_id,weight_kg,date_of_birth,available,phone)
                SELECT ?, ?, 'A+', id, 70, DATE '2000-01-01', TRUE, '03001234567' FROM cities WHERE name='Lahore'
                """, DONOR_ID, DONOR_USER_ID);
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,urgency,status,expires_at)
                VALUES (?, ?, 'A+', 2, 'NORMAL', 'OPEN', ?)
                """, REQUEST_ID, HOSPITAL_ID, OffsetDateTime.ofInstant(NOW.plusSeconds(3600), ZoneOffset.UTC));
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,urgency,status,expires_at)
                VALUES (?, ?, 'A+', 2, 'NORMAL', 'OPEN', ?)
                """, OTHER_REQUEST_ID, HOSPITAL_ID, OffsetDateTime.ofInstant(NOW.plusSeconds(3600), ZoneOffset.UTC));
    }

    @Test
    void revealFailsClosedWhenAuditWriteFails() {
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (401,?,?,85,'ACCEPTED')",
                REQUEST_ID, DONOR_ID);
        failAuditWrite.set(true);

        assertThrows(DataAccessResourceFailureException.class,
                () -> service.revealDonorContact(REQUEST_ID, 401L, HOSPITAL_USER_ID, "192.0.2.10"));
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs", Long.class));
    }

    @Test
    void revealRejectsNonAcceptedAndCrossRequestMatchesWithoutAuditing() {
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (401,?,?,85,'PENDING')",
                REQUEST_ID, DONOR_ID);
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (402,?,?,85,'ACCEPTED')",
                OTHER_REQUEST_ID, DONOR_ID);

        assertThrows(BusinessRuleException.class,
                () -> service.revealDonorContact(REQUEST_ID, 401L, HOSPITAL_USER_ID, "192.0.2.10"));
        assertThrows(BusinessRuleException.class,
                () -> service.revealDonorContact(REQUEST_ID, 402L, HOSPITAL_USER_ID, "192.0.2.10"));
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs", Long.class));
    }

    @Test
    void revealSucceedsForAcceptedMatchAndWritesPiiFreeAuditRow() {
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (401,?,?,85,'ACCEPTED')",
                REQUEST_ID, DONOR_ID);

        RevealedContactResponse revealed = service.revealDonorContact(
                REQUEST_ID, 401L, HOSPITAL_USER_ID, "192.0.2.10");

        assertEquals("Ali Khan", revealed.name());
        assertEquals("0300-1234567", revealed.phone());
        assertEquals("donor@example.test", revealed.email());

        Map<String, Object> audit = jdbc.queryForMap(
                "SELECT entity, entity_id, action, old_value, new_value, actor_user_id, ip_address FROM audit_logs");
        assertEquals("REQUEST_MATCH", audit.get("ENTITY"));
        assertEquals(401L, audit.get("ENTITY_ID"));
        assertEquals("REVEAL", audit.get("ACTION"));
        assertEquals("ACCEPTED", audit.get("OLD_VALUE"));
        assertEquals("ACCEPTED", audit.get("NEW_VALUE"));
        assertEquals(HOSPITAL_USER_ID, audit.get("ACTOR_USER_ID"));
        assertEquals("192.0.2.10", audit.get("IP_ADDRESS"));
        assertNull(ContactRevealService.maskPhone(null));
    }
}
