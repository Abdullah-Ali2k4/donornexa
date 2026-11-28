package org.donornexa.backend.service;

import org.donornexa.backend.exception.BusinessRuleException;
import org.donornexa.backend.support.ConcurrencyTestHarness;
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
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:request-expiry;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE"
})
@Import(RequestExpiryServiceIntegrationTest.TestConfig.class)
class RequestExpiryServiceIntegrationTest {
    private static final Instant NOW = Instant.parse("2026-06-15T12:00:00Z");
    private static final long HOSPITAL_USER_ID = 50;
    private static final long HOSPITAL_ID = 51;
    private static final long DONOR_1_USER_ID = 1001;
    private static final long DONOR_1_ID = 201;
    private static final long DONOR_2_USER_ID = 1002;
    private static final long DONOR_2_ID = 202;
    private static final long DONOR_3_USER_ID = 1003;
    private static final long DONOR_3_ID = 203;

    @TestConfiguration
    static class TestConfig {
        @Bean
        @Primary
        Clock requestExpiryClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }

        @Bean
        ExpiryTestControl expiryTestControl() {
            return new ExpiryTestControl();
        }

        @Bean
        @Primary
        AuditService controlledAuditService(JdbcTemplate jdbc, Clock clock, ExpiryTestControl control) {
            return new AuditService(jdbc, clock) {
                @Override
                public void record(String entityType, Long entityId, String action,
                                   String oldStatus, String newStatus, Long actorUserId, String ipAddress) {
                    super.record(entityType, entityId, action, oldStatus, newStatus, actorUserId, ipAddress);
                    if (control.pauseOnRequestAudit.get()
                            && "BLOOD_REQUEST".equals(entityType) && "EXPIRE".equals(action)) {
                        control.requestAuditReached.countDown();
                        try {
                            if (!control.releaseRequestAudit.await(5, TimeUnit.SECONDS)) {
                                throw new IllegalStateException("Timed out waiting to release expiry audit");
                            }
                        } catch (InterruptedException exception) {
                            Thread.currentThread().interrupt();
                            throw new IllegalStateException("Expiry audit interrupted", exception);
                        }
                    }
                    if (control.failOnMatchAudit.get() && "REQUEST_MATCH".equals(entityType)) {
                        throw new IllegalStateException("Simulated expiry audit failure");
                    }
                }
            };
        }
    }

    static final class ExpiryTestControl {
        final AtomicBoolean failOnMatchAudit = new AtomicBoolean();
        final AtomicBoolean pauseOnRequestAudit = new AtomicBoolean();
        CountDownLatch requestAuditReached = new CountDownLatch(1);
        CountDownLatch releaseRequestAudit = new CountDownLatch(1);

        void reset() {
            failOnMatchAudit.set(false);
            pauseOnRequestAudit.set(false);
            requestAuditReached = new CountDownLatch(1);
            releaseRequestAudit = new CountDownLatch(1);
        }
    }

    @Autowired private RequestExpiryService expiryService;
    @Autowired private MatchResponseService matchResponseService;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ExpiryTestControl control;

    @BeforeEach
    void resetDatabase() {
        control.reset();
        jdbc.update("DELETE FROM audit_logs");
        jdbc.update("DELETE FROM notifications");
        jdbc.update("DELETE FROM donations");
        jdbc.update("DELETE FROM request_matches");
        jdbc.update("DELETE FROM blood_requests");
        jdbc.update("DELETE FROM blood_inventory");
        jdbc.update("DELETE FROM hospitals");
        jdbc.update("DELETE FROM donors");
        jdbc.update("DELETE FROM users");

        jdbc.update("INSERT INTO users(id,email,password_hash,user_role) VALUES (?,?,?,?)",
                HOSPITAL_USER_ID, "hospital@example.test", "hash", "HOSPITAL");
        jdbc.update("INSERT INTO hospitals(id,user_id,city_id,name,phone,verification_status) "
                        + "SELECT ?, ?, id, 'Test Hospital', '03000000000', 'VERIFIED' "
                        + "FROM cities WHERE name='Lahore'",
                HOSPITAL_ID, HOSPITAL_USER_ID);
        addDonor(DONOR_1_ID, DONOR_1_USER_ID);
        addDonor(DONOR_2_ID, DONOR_2_USER_ID);
        addDonor(DONOR_3_ID, DONOR_3_USER_ID);
    }

    @Test
    void sweepExpiresOnlyOverdueOpenRequestsAndResolvesOnlyPendingMatches() {
        addRequest(301, "OPEN", NOW.minusSeconds(1));
        addMatch(401, 301, DONOR_1_ID, "PENDING");
        addMatch(402, 301, DONOR_2_ID, "PENDING");
        addMatch(403, 301, DONOR_3_ID, "ACCEPTED");

        addRequest(302, "OPEN", NOW.plusSeconds(1));
        addMatch(404, 302, DONOR_1_ID, "PENDING");
        addRequest(303, "FULFILLED", NOW.minusSeconds(60));
        addMatch(405, 303, DONOR_2_ID, "PENDING");

        assertEquals(1, expiryService.expireOverdueRequests());

        assertEquals("EXPIRED", statusOfRequest(301));
        assertEquals("NO_RESPONSE", statusOfMatch(401));
        assertEquals("NO_RESPONSE", statusOfMatch(402));
        assertEquals("ACCEPTED", statusOfMatch(403));
        assertEquals("OPEN", statusOfRequest(302));
        assertEquals("PENDING", statusOfMatch(404));
        assertEquals("FULFILLED", statusOfRequest(303));
        assertEquals("PENDING", statusOfMatch(405));

        List<Map<String, Object>> audits = jdbc.queryForList("""
                SELECT entity, entity_id, action, old_value, new_value, actor_user_id, ip_address
                FROM audit_logs ORDER BY id
                """);
        assertEquals(3, audits.size());
        assertEquals("BLOOD_REQUEST", audits.get(0).get("ENTITY"));
        assertEquals("EXPIRE", audits.get(0).get("ACTION"));
        assertEquals("OPEN", audits.get(0).get("OLD_VALUE"));
        assertEquals("EXPIRED", audits.get(0).get("NEW_VALUE"));
        for (Map<String, Object> audit : audits) {
            assertNull(audit.get("ACTOR_USER_ID"));
            assertNull(audit.get("IP_ADDRESS"));
        }
    }

    @Test
    void sweepIsIdempotent() {
        addRequest(301, "OPEN", NOW);
        addMatch(401, 301, DONOR_1_ID, "PENDING");

        assertEquals(1, expiryService.expireOverdueRequests());
        long auditsAfterFirstRun = jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs", Long.class);

        assertEquals(0, expiryService.expireOverdueRequests());
        assertEquals(auditsAfterFirstRun,
                jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs", Long.class));
    }

    @Test
    void auditFailureRollsBackRequestMatchesAndAuditRows() {
        addRequest(301, "OPEN", NOW.minusSeconds(1));
        addMatch(401, 301, DONOR_1_ID, "PENDING");
        control.failOnMatchAudit.set(true);

        assertThrows(IllegalStateException.class, () -> expiryService.expireOverdueRequests());

        assertEquals("OPEN", statusOfRequest(301));
        assertEquals("PENDING", statusOfMatch(401));
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs", Long.class));
    }

    @Test
    void acceptWaitingOnExpiryLockFailsAndCannotReviveExpiredRequest() throws Exception {
        addRequest(301, "OPEN", NOW.minusSeconds(1));
        addMatch(401, 301, DONOR_1_ID, "PENDING");
        control.pauseOnRequestAudit.set(true);
        AtomicReference<Thread> acceptThread = new AtomicReference<>();

        try (var executor = Executors.newFixedThreadPool(2)) {
            Future<Integer> expiry = executor.submit(expiryService::expireOverdueRequests);
            assertTrue(control.requestAuditReached.await(5, TimeUnit.SECONDS));

            Future<Throwable> accept = executor.submit(() -> {
                acceptThread.set(Thread.currentThread());
                try {
                    matchResponseService.accept(301, DONOR_1_USER_ID, "192.0.2.10");
                    return null;
                } catch (Throwable error) {
                    return error;
                }
            });
            while (acceptThread.get() == null) {
                Thread.onSpinWait();
            }
            ConcurrencyTestHarness.awaitContendedState(acceptThread.get(), Duration.ofSeconds(2));
            control.releaseRequestAudit.countDown();

            assertEquals(1, expiry.get(5, TimeUnit.SECONDS));
            Throwable acceptError = accept.get(5, TimeUnit.SECONDS);
            assertTrue(acceptError instanceof BusinessRuleException,
                    "Expected BusinessRuleException, got " + acceptError);
        } finally {
            control.releaseRequestAudit.countDown();
        }

        assertEquals("EXPIRED", statusOfRequest(301));
        assertEquals("NO_RESPONSE", statusOfMatch(401));
        assertEquals(0L, jdbc.queryForObject(
                "SELECT COUNT(*) FROM audit_logs WHERE action='ACCEPT'", Long.class));
    }

    @Test
    void overdueRequestCannotBeAcceptedBeforeTheSweepRuns() {
        addRequest(301, "OPEN", NOW);
        addMatch(401, 301, DONOR_1_ID, "PENDING");

        assertThrows(BusinessRuleException.class,
                () -> matchResponseService.accept(301, DONOR_1_USER_ID, "192.0.2.10"));

        assertEquals("OPEN", statusOfRequest(301));
        assertEquals("PENDING", statusOfMatch(401));
        assertFalse(jdbc.queryForObject(
                "SELECT COUNT(*) > 0 FROM audit_logs", Boolean.class));
    }

    private void addDonor(long donorId, long userId) {
        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,active) VALUES (?,?,?,?,TRUE)",
                userId, "donor" + userId + "@example.test", "hash", "DONOR");
        jdbc.update("""
                INSERT INTO donors(id,user_id,blood_group,city_id,weight_kg,date_of_birth,available)
                SELECT ?, ?, 'A+', id, 70, '2000-01-01', TRUE FROM cities WHERE name='Lahore'
                """, donorId, userId);
    }

    private void addRequest(long requestId, String status, Instant expiresAt) {
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,urgency,status,expires_at)
                VALUES (?, ?, 'A+', 2, 'NORMAL', ?, ?)
                """, requestId, HOSPITAL_ID, status, OffsetDateTime.ofInstant(expiresAt, ZoneOffset.UTC));
    }

    private void addMatch(long matchId, long requestId, long donorId, String status) {
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (?,?,?,80,?)",
                matchId, requestId, donorId, status);
    }

    private String statusOfRequest(long requestId) {
        return jdbc.queryForObject("SELECT status FROM blood_requests WHERE id=?", String.class, requestId);
    }

    private String statusOfMatch(long matchId) {
        return jdbc.queryForObject("SELECT status FROM request_matches WHERE id=?", String.class, matchId);
    }
}
