package org.donornexa.backend.service;

import org.donornexa.backend.dto.BloodRequestResponse;
import org.donornexa.backend.dto.CreateBloodRequestRequest;
import org.donornexa.backend.entity.BloodGroup;
import org.donornexa.backend.entity.Urgency;
import org.donornexa.backend.exception.BusinessRuleException;
import org.donornexa.backend.support.ConcurrencyTestHarness;
import org.donornexa.backend.support.ConcurrencyTestHarness.Outcome;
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
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:blood-request-service;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE"
})
@Import(BloodRequestServiceIntegrationTest.TestConfig.class)
class BloodRequestServiceIntegrationTest {
    private static final ZoneId KARACHI = ZoneId.of("Asia/Karachi");
    private static final Instant NOW = Instant.parse("2026-06-15T12:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 6, 15);
    private static final long HOSPITAL_USER_ID = 50;
    private static final long HOSPITAL_ID = 51;
    private static final long DONOR_USER_ID = 1001;
    private static final long DONOR_ID = 201;

    @TestConfiguration
    static class TestConfig {
        @Bean
        @Primary
        Clock bloodRequestTestClock() {
            return Clock.fixed(NOW, KARACHI);
        }

        @Bean
        AtomicBoolean failOnBloodRequestAudit() {
            return new AtomicBoolean(false);
        }

        @Bean
        @Primary
        AuditService faultInjectableAuditService(JdbcTemplate jdbc, Clock clock, AtomicBoolean failOnBloodRequestAudit) {
            return new AuditService(jdbc, clock) {
                @Override
                public void record(String entityType, Long entityId, String action,
                                   String oldStatus, String newStatus, Long actorUserId, String ipAddress) {
                    super.record(entityType, entityId, action, oldStatus, newStatus, actorUserId, ipAddress);
                    if (failOnBloodRequestAudit.get() && "BLOOD_REQUEST".equals(entityType)) {
                        throw new IllegalStateException("Forced failure after blood request audit");
                    }
                }
            };
        }
    }

    @Autowired private BloodRequestService service;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private AtomicBoolean failOnBloodRequestAudit;

    @BeforeEach
    void resetFixtures() {
        failOnBloodRequestAudit.set(false);
        jdbc.update("DELETE FROM audit_logs");
        jdbc.update("DELETE FROM notifications");
        jdbc.update("DELETE FROM donations");
        jdbc.update("DELETE FROM request_matches");
        jdbc.update("DELETE FROM blood_requests");
        jdbc.update("DELETE FROM blood_inventory");
        jdbc.update("DELETE FROM hospitals");
        jdbc.update("DELETE FROM donors");
        jdbc.update("DELETE FROM users");

        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,active) VALUES (?,?,?, ?,TRUE)",
                HOSPITAL_USER_ID, "hospital@example.test", "hash", "HOSPITAL");
        jdbc.update("""
                INSERT INTO hospitals(id,user_id,city_id,name,phone,verification_status)
                SELECT ?, ?, id, 'Verified Hospital', '03001112222', 'VERIFIED' FROM cities WHERE name='Lahore'
                """, HOSPITAL_ID, HOSPITAL_USER_ID);
        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,active) VALUES (?,?,?,?,TRUE)",
                DONOR_USER_ID, "donor@example.test", "hash", "DONOR");
        jdbc.update("""
                INSERT INTO donors(id,user_id,blood_group,city_id,weight_kg,date_of_birth,available)
                SELECT ?, ?, 'A+', id, 70, ?, TRUE FROM cities WHERE name='Lahore'
                """, DONOR_ID, DONOR_USER_ID, TODAY.minusYears(25));
    }

    @Test
    void createPersistsOpenRequestAuditsAndRunsMatchingInOneTransaction() {
        BloodRequestResponse created = service.create(
                request(Urgency.NORMAL), HOSPITAL_USER_ID, "192.0.2.10");

        assertEquals("OPEN", created.status());
        assertEquals(0, created.unitsFulfilled());
        assertEquals(1, created.matchedDonorCount());
        assertEquals(1L, jdbc.queryForObject(
                "SELECT COUNT(*) FROM blood_requests WHERE id=? AND status='OPEN'", Long.class, created.id()));
        assertEquals(1L, jdbc.queryForObject(
                "SELECT COUNT(*) FROM request_matches WHERE request_id=? AND status='PENDING'", Long.class, created.id()));
        assertEquals(1L, jdbc.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE user_id=?", Long.class, DONOR_USER_ID));

        Map<String, Object> audit = jdbc.queryForMap(
                "SELECT entity, entity_id, action, old_value, new_value, actor_user_id FROM audit_logs WHERE entity='BLOOD_REQUEST'");
        assertEquals(created.id(), audit.get("ENTITY_ID"));
        assertEquals("CREATE", audit.get("ACTION"));
        assertEquals(null, audit.get("OLD_VALUE"));
        assertEquals("OPEN", audit.get("NEW_VALUE"));
        assertEquals(HOSPITAL_USER_ID, audit.get("ACTOR_USER_ID"));
    }

    @Test
    void enforcesMaxThreeOpenCriticalRequestsAndFreesSlotOnTerminalStatus() {
        BloodRequestResponse first = service.create(request(Urgency.CRITICAL), HOSPITAL_USER_ID, "192.0.2.10");
        service.create(request(Urgency.CRITICAL), HOSPITAL_USER_ID, "192.0.2.10");
        service.create(request(Urgency.CRITICAL), HOSPITAL_USER_ID, "192.0.2.10");

        assertThrows(BusinessRuleException.class,
                () -> service.create(request(Urgency.CRITICAL), HOSPITAL_USER_ID, "192.0.2.10"));
        assertEquals(3L, jdbc.queryForObject(
                "SELECT COUNT(*) FROM blood_requests WHERE urgency='CRITICAL'", Long.class));

        // URGENT and NORMAL are unaffected by the CRITICAL cap.
        service.create(request(Urgency.URGENT), HOSPITAL_USER_ID, "192.0.2.10");
        service.create(request(Urgency.NORMAL), HOSPITAL_USER_ID, "192.0.2.10");

        // Terminal status frees one CRITICAL slot.
        jdbc.update("UPDATE blood_requests SET status='FULFILLED' WHERE id=?", first.id());
        service.create(request(Urgency.CRITICAL), HOSPITAL_USER_ID, "192.0.2.10");
        assertEquals(3L, jdbc.queryForObject(
                "SELECT COUNT(*) FROM blood_requests WHERE status='OPEN' AND urgency='CRITICAL'", Long.class));
    }

    @Test
    void concurrentCriticalCreatesWithTwoOpenYieldOnlyOneWinner() throws Exception {
        service.create(request(Urgency.CRITICAL), HOSPITAL_USER_ID, "192.0.2.10");
        service.create(request(Urgency.CRITICAL), HOSPITAL_USER_ID, "192.0.2.10");

        List<Outcome<BloodRequestResponse>> outcomes = ConcurrencyTestHarness.runConcurrently(
                () -> service.create(request(Urgency.CRITICAL), HOSPITAL_USER_ID, "192.0.2.10"),
                () -> service.create(request(Urgency.CRITICAL), HOSPITAL_USER_ID, "192.0.2.11"));

        assertEquals(1L, outcomes.stream().filter(Outcome::isSuccess).count());
        assertEquals(1L, outcomes.stream().filter(o -> o.error() instanceof BusinessRuleException).count());
        assertEquals(3L, jdbc.queryForObject(
                "SELECT COUNT(*) FROM blood_requests WHERE status='OPEN' AND urgency='CRITICAL'", Long.class));
    }

    @Test
    void failureAfterAuditRollsBackRequestAuditAndMatchesTogether() {
        failOnBloodRequestAudit.set(true);

        assertThrows(IllegalStateException.class,
                () -> service.create(request(Urgency.NORMAL), HOSPITAL_USER_ID, "192.0.2.10"));

        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM blood_requests", Long.class));
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM request_matches", Long.class));
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM notifications", Long.class));
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs", Long.class));
    }

    private CreateBloodRequestRequest request(Urgency urgency) {
        return new CreateBloodRequestRequest(
                BloodGroup.A_POSITIVE,
                2,
                urgency,
                OffsetDateTime.ofInstant(NOW.plusSeconds(7200), KARACHI),
                "ICU-2",
                "Trauma case");
    }
}
