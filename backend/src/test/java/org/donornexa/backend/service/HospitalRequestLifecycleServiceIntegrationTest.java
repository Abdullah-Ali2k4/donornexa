package org.donornexa.backend.service;

import org.donornexa.backend.dto.RequestLifecycleResponse;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:request-lifecycle-service;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE"
})
@Import(HospitalRequestLifecycleServiceIntegrationTest.TestConfig.class)
class HospitalRequestLifecycleServiceIntegrationTest {
    private static final ZoneId KARACHI = ZoneId.of("Asia/Karachi");
    private static final Instant NOW = Instant.parse("2026-06-15T12:00:00Z");
    private static final long HOSPITAL_USER_ID = 50;
    private static final long HOSPITAL_ID = 51;
    private static final long DONOR_1_USER_ID = 101;
    private static final long DONOR_1_ID = 201;
    private static final long DONOR_2_USER_ID = 102;
    private static final long DONOR_2_ID = 202;
    private static final long DONOR_3_USER_ID = 103;
    private static final long DONOR_3_ID = 203;

    @TestConfiguration
    static class TestConfig {
        @Bean
        @Primary
        Clock lifecycleClock() {
            return Clock.fixed(NOW, KARACHI);
        }

        @Bean
        AtomicBoolean failLifecycleAudit() {
            return new AtomicBoolean(false);
        }

        @Bean
        @Primary
        AuditService faultInjectableLifecycleAudit(
                JdbcTemplate jdbc, Clock clock, AtomicBoolean failLifecycleAudit) {
            return new AuditService(jdbc, clock) {
                @Override
                public void record(String entityType, Long entityId, String action,
                                   String oldStatus, String newStatus, Long actorUserId, String ipAddress) {
                    super.record(entityType, entityId, action, oldStatus, newStatus, actorUserId, ipAddress);
                    if (failLifecycleAudit.get() && "BLOOD_REQUEST".equals(entityType)) {
                        throw new IllegalStateException("Forced failure after lifecycle audit");
                    }
                }
            };
        }
    }

    @Autowired private HospitalRequestLifecycleService service;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private AtomicBoolean failLifecycleAudit;

    @BeforeEach
    void resetFixtures() {
        failLifecycleAudit.set(false);
        jdbc.update("DELETE FROM audit_logs");
        jdbc.update("DELETE FROM notifications");
        jdbc.update("DELETE FROM donations");
        jdbc.update("DELETE FROM request_matches");
        jdbc.update("DELETE FROM blood_requests");
        jdbc.update("DELETE FROM blood_inventory");
        jdbc.update("DELETE FROM hospitals");
        jdbc.update("DELETE FROM donors");
        jdbc.update("DELETE FROM users");

        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,active) VALUES (?,?,?,?,TRUE)",
                HOSPITAL_USER_ID, "hosp@test", "hash", "HOSPITAL");
        jdbc.update("""
                INSERT INTO hospitals(id,user_id,city_id,name,phone,verification_status,trust_score)
                SELECT ?, ?, id, 'Lahore General', '03001112222', 'VERIFIED', 100 FROM cities WHERE name='Lahore'
                """, HOSPITAL_ID, HOSPITAL_USER_ID);

        addDonor(DONOR_1_ID, DONOR_1_USER_ID, "d1@test");
        addDonor(DONOR_2_ID, DONOR_2_USER_ID, "d2@test");
        addDonor(DONOR_3_ID, DONOR_3_USER_ID, "d3@test");
    }

    @Test
    void closePreservesCompletedDonationsInventoryWithdrawsPendingAndLeavesTrustUnchanged() {
        long requestId = addRequest(300L, 3, 1, "OPEN", NOW.plusSeconds(3600));
        long completedMatch = addMatch(400L, requestId, DONOR_1_ID, "COMPLETED");
        long acceptedMatch = addMatch(401L, requestId, DONOR_2_ID, "ACCEPTED");
        long pendingMatch = addMatch(402L, requestId, DONOR_3_ID, "PENDING");
        jdbc.update("INSERT INTO donations(id,match_id,units,donated_on,verified_by) VALUES (500,?,1,?,?)",
                completedMatch, LocalDate.of(2026, 6, 15), HOSPITAL_USER_ID);
        jdbc.update("INSERT INTO blood_inventory(hospital_id,blood_group,units_available) VALUES (?,'A+',1)",
                HOSPITAL_ID);

        RequestLifecycleResponse res = service.close(requestId, HOSPITAL_USER_ID, "192.0.2.10");

        assertEquals("CLOSED", res.status());
        assertEquals(1, res.withdrawnOffers());
        assertEquals(1, res.preservedAcceptedOffers());
        assertEquals(100, res.trustScore());
        assertFalse(res.trustPenaltyApplied());

        assertEquals("CLOSED", freshScalar("SELECT status FROM blood_requests WHERE id=?", String.class, requestId));
        assertEquals(1, freshScalar("SELECT units_available FROM blood_inventory WHERE hospital_id=? AND blood_group='A+'",
                Integer.class, HOSPITAL_ID));
        assertEquals("COMPLETED", freshScalar("SELECT status FROM request_matches WHERE id=?", String.class, completedMatch));
        assertEquals("ACCEPTED", freshScalar("SELECT status FROM request_matches WHERE id=?", String.class, acceptedMatch));
        assertEquals("WITHDRAWN", freshScalar("SELECT status FROM request_matches WHERE id=?", String.class, pendingMatch));
        assertEquals(100, freshScalar("SELECT trust_score FROM hospitals WHERE id=?", Integer.class, HOSPITAL_ID));
        assertEquals(1L, freshScalar("SELECT COUNT(*) FROM audit_logs WHERE entity='BLOOD_REQUEST' AND action='CLOSE'", Long.class));
        assertEquals(1L, freshScalar("SELECT COUNT(*) FROM audit_logs WHERE entity='REQUEST_MATCH' AND action='WITHDRAW'", Long.class));
        assertEquals(0L, freshScalar("SELECT COUNT(*) FROM audit_logs WHERE action='TRUST_PENALTY'", Long.class));
    }

    @Test
    void closeRejectsZeroCompletedDonationsAndCancelRejectsCompletedDonations() {
        long zeroDoneReq = addRequest(301L, 2, 0, "OPEN", NOW.plusSeconds(3600));
        assertThrows(BusinessRuleException.class, () -> service.close(zeroDoneReq, HOSPITAL_USER_ID, "192.0.2.10"));

        long partialDoneReq = addRequest(302L, 2, 1, "OPEN", NOW.plusSeconds(3600));
        long completedMatch = addMatch(403L, partialDoneReq, DONOR_1_ID, "COMPLETED");
        jdbc.update("INSERT INTO donations(id,match_id,units,donated_on,verified_by) VALUES (501,?,1,?,?)",
                completedMatch, LocalDate.of(2026, 6, 15), HOSPITAL_USER_ID);
        assertThrows(BusinessRuleException.class, () -> service.cancel(partialDoneReq, HOSPITAL_USER_ID, "192.0.2.10"));
    }

    @Test
    void cancelWithNoAcceptedMatchesLeavesTrustUnchangedAndWithdrawsPendingOffers() {
        long requestId = addRequest(300L, 2, 0, "OPEN", NOW.plusSeconds(3600));
        long pendingMatch = addMatch(400L, requestId, DONOR_1_ID, "PENDING");

        RequestLifecycleResponse res = service.cancel(requestId, HOSPITAL_USER_ID, "192.0.2.10");

        assertEquals("CANCELLED", res.status());
        assertEquals(1, res.withdrawnOffers());
        assertEquals(0, res.preservedAcceptedOffers());
        assertEquals(100, res.trustScore());
        assertFalse(res.trustPenaltyApplied());
        assertEquals("WITHDRAWN", freshScalar("SELECT status FROM request_matches WHERE id=?", String.class, pendingMatch));
        assertEquals(100, freshScalar("SELECT trust_score FROM hospitals WHERE id=?", Integer.class, HOSPITAL_ID));
    }

    @Test
    void cancelWithAcceptedMatchesDecrementsTrustOnceAndFloorsAtZero() {
        long req1 = addRequest(300L, 2, 0, "OPEN", NOW.plusSeconds(3600));
        long acceptedMatch = addMatch(400L, req1, DONOR_1_ID, "ACCEPTED");
        long pendingMatch = addMatch(401L, req1, DONOR_2_ID, "PENDING");

        RequestLifecycleResponse res1 = service.cancel(req1, HOSPITAL_USER_ID, "192.0.2.10");
        assertEquals("CANCELLED", res1.status());
        assertEquals(90, res1.trustScore());
        assertTrue(res1.trustPenaltyApplied());
        assertEquals("ACCEPTED", freshScalar("SELECT status FROM request_matches WHERE id=?", String.class, acceptedMatch));
        assertEquals("WITHDRAWN", freshScalar("SELECT status FROM request_matches WHERE id=?", String.class, pendingMatch));
        assertEquals(90, freshScalar("SELECT trust_score FROM hospitals WHERE id=?", Integer.class, HOSPITAL_ID));

        // Retrying cancel on an already-cancelled request must fail with 409 and NOT apply penalty again.
        assertThrows(BusinessRuleException.class, () -> service.cancel(req1, HOSPITAL_USER_ID, "192.0.2.10"));
        assertEquals(90, freshScalar("SELECT trust_score FROM hospitals WHERE id=?", Integer.class, HOSPITAL_ID));

        // Lower trust_score to 5 and confirm cancelling another accepted request floors at 0.
        jdbc.update("UPDATE hospitals SET trust_score = 5 WHERE id = ?", HOSPITAL_ID);
        long req2 = addRequest(301L, 2, 0, "OPEN", NOW.plusSeconds(3600));
        addMatch(402L, req2, DONOR_1_ID, "ACCEPTED");

        RequestLifecycleResponse res2 = service.cancel(req2, HOSPITAL_USER_ID, "192.0.2.10");
        assertEquals(0, res2.trustScore());
        assertEquals(0, freshScalar("SELECT trust_score FROM hospitals WHERE id=?", Integer.class, HOSPITAL_ID));
    }

    @Test
    void cancelRejectsPastDeadlineAndTerminalRequests() {
        long overdue = addRequest(300L, 2, 0, "OPEN", NOW.minusSeconds(1));
        assertThrows(BusinessRuleException.class, () -> service.cancel(overdue, HOSPITAL_USER_ID, "192.0.2.10"));
        assertEquals("OPEN", freshScalar("SELECT status FROM blood_requests WHERE id=?", String.class, overdue));

        long fulfilled = addRequest(301L, 2, 2, "FULFILLED", NOW.plusSeconds(3600));
        assertThrows(BusinessRuleException.class, () -> service.cancel(fulfilled, HOSPITAL_USER_ID, "192.0.2.10"));

        long expired = addRequest(302L, 2, 0, "EXPIRED", NOW.plusSeconds(3600));
        assertThrows(BusinessRuleException.class, () -> service.cancel(expired, HOSPITAL_USER_ID, "192.0.2.10"));
    }

    @Test
    void blockedCancelFailsWhenExpiryWinsLockAndNeverRevivesExpiredRequest() throws Exception {
        long requestId = addRequest(300L, 2, 0, "OPEN", NOW.plusSeconds(3600));
        long matchId = addMatch(400L, requestId, DONOR_1_ID, "PENDING");
        addMatch(401L, requestId, DONOR_2_ID, "ACCEPTED");

        CountDownLatch lockHeld = new CountDownLatch(1);
        CountDownLatch cancelEntered = new CountDownLatch(1);
        AtomicReference<Thread> cancelThreadRef = new AtomicReference<>();

        try (var executor = Executors.newFixedThreadPool(2)) {
            Future<Throwable> cancelFuture = executor.submit(() -> {
                cancelThreadRef.set(Thread.currentThread());
                assertTrue(lockHeld.await(5, TimeUnit.SECONDS));
                cancelEntered.countDown();
                try {
                    service.cancel(requestId, HOSPITAL_USER_ID, "192.0.2.10");
                    return null;
                } catch (Throwable error) {
                    return error;
                }
            });

            Future<?> expiryFuture = executor.submit(() -> {
                new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                    jdbc.queryForObject("SELECT id FROM blood_requests WHERE id=? FOR UPDATE", Long.class, requestId);
                    lockHeld.countDown();
                    try {
                        assertTrue(cancelEntered.await(5, TimeUnit.SECONDS));
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError(interrupted);
                    }
                    ConcurrencyTestHarness.awaitContendedState(cancelThreadRef.get(), Duration.ofMillis(1500));
                    jdbc.update("UPDATE blood_requests SET status='EXPIRED' WHERE id=?", requestId);
                });
                return null;
            });

            expiryFuture.get(10, TimeUnit.SECONDS);
            Throwable cancelError = cancelFuture.get(10, TimeUnit.SECONDS);
            assertTrue(cancelError instanceof BusinessRuleException,
                    "Expected BusinessRuleException, got " + cancelError);
        }

        assertEquals("EXPIRED", freshScalar("SELECT status FROM blood_requests WHERE id=?", String.class, requestId));
        assertEquals("PENDING", freshScalar("SELECT status FROM request_matches WHERE id=?", String.class, matchId));
        assertEquals(100, freshScalar("SELECT trust_score FROM hospitals WHERE id=?", Integer.class, HOSPITAL_ID));
        assertEquals(0L, freshScalar("SELECT COUNT(*) FROM audit_logs WHERE action='CANCEL'", Long.class));
    }

    @Test
    void concurrentCancelAndExpiryYieldSingleTerminalState() throws Exception {
        long requestId = addRequest(300L, 2, 0, "OPEN", NOW.plusSeconds(3600));
        addMatch(400L, requestId, DONOR_1_ID, "ACCEPTED");

        List<Outcome<String>> outcomes = ConcurrencyTestHarness.runConcurrently(
                () -> service.cancel(requestId, HOSPITAL_USER_ID, "192.0.2.10").status(),
                () -> new TransactionTemplate(transactionManager).execute(status -> {
                    String current = jdbc.queryForObject(
                            "SELECT status FROM blood_requests WHERE id=? FOR UPDATE", String.class, requestId);
                    if (!"OPEN".equals(current)) {
                        throw new BusinessRuleException("Already terminal: " + current);
                    }
                    jdbc.update("UPDATE blood_requests SET status='EXPIRED' WHERE id=?", requestId);
                    return "EXPIRED";
                }));

        assertEquals(1L, outcomes.stream().filter(Outcome::isSuccess).count());
        assertEquals(1L, outcomes.stream().filter(o -> o.error() instanceof BusinessRuleException).count());

        String finalStatus = freshScalar("SELECT status FROM blood_requests WHERE id=?", String.class, requestId);
        assertTrue("CANCELLED".equals(finalStatus) || "EXPIRED".equals(finalStatus));
        int expectedTrust = "CANCELLED".equals(finalStatus) ? 90 : 100;
        assertEquals(expectedTrust, freshScalar("SELECT trust_score FROM hospitals WHERE id=?", Integer.class, HOSPITAL_ID));
    }

    @Test
    void failureAfterAuditRollsBackStatusMatchesAndTrust() {
        long requestId = addRequest(300L, 2, 0, "OPEN", NOW.plusSeconds(3600));
        long pendingMatch = addMatch(400L, requestId, DONOR_1_ID, "PENDING");
        addMatch(401L, requestId, DONOR_2_ID, "ACCEPTED");
        failLifecycleAudit.set(true);

        assertThrows(IllegalStateException.class, () -> service.cancel(requestId, HOSPITAL_USER_ID, "192.0.2.10"));

        assertEquals("OPEN", freshScalar("SELECT status FROM blood_requests WHERE id=?", String.class, requestId));
        assertEquals("PENDING", freshScalar("SELECT status FROM request_matches WHERE id=?", String.class, pendingMatch));
        assertEquals(100, freshScalar("SELECT trust_score FROM hospitals WHERE id=?", Integer.class, HOSPITAL_ID));
        assertEquals(0L, freshScalar("SELECT COUNT(*) FROM audit_logs", Long.class));
    }

    private void addDonor(long donorId, long userId, String email) {
        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,active) VALUES (?,?,?,'DONOR',TRUE)",
                userId, email, "hash");
        jdbc.update("""
                INSERT INTO donors(id,user_id,blood_group,city_id,weight_kg,date_of_birth,available)
                SELECT ?, ?, 'A+', id, 70, ?, TRUE FROM cities WHERE name='Lahore'
                """, donorId, userId, LocalDate.of(1996, 1, 1));
    }

    private long addRequest(long requestId, int unitsNeeded, int unitsFulfilled, String status, Instant expiresAt) {
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,units_fulfilled,urgency,status,expires_at)
                VALUES (?,?,?,?,?,?,?,?)
                """, requestId, HOSPITAL_ID, "A+", unitsNeeded, unitsFulfilled, "URGENT", status,
                OffsetDateTime.ofInstant(expiresAt, KARACHI));
        return requestId;
    }

    private long addMatch(long matchId, long requestId, long donorId, String status) {
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (?,?,?,85.0,?)",
                matchId, requestId, donorId, status);
        return matchId;
    }

    private <T> T freshScalar(String sql, Class<T> type, Object... args) {
        return new TransactionTemplate(transactionManager)
                .execute(status -> jdbc.queryForObject(sql, type, args));
    }
}
