package org.donornexa.backend.service;

import org.donornexa.backend.dto.MatchResponseResult;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:match-response;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE"
})
@Import(MatchResponseServiceIntegrationTest.TestConfig.class)
class MatchResponseServiceIntegrationTest {
    private static final Instant NOW = Instant.parse("2026-06-15T12:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 6, 15);
    private static final long HOSPITAL_USER_ID = 50;
    private static final long HOSPITAL_ID = 51;
    private static final long ADMIN_USER_ID = 52;
    private static final long DONOR_1_USER_ID = 1001;
    private static final long DONOR_1_ID = 201;
    private static final long DONOR_2_USER_ID = 1002;
    private static final long DONOR_2_ID = 202;
    private static final long DONOR_3_USER_ID = 1003;
    private static final long DONOR_3_ID = 203;
    private static final long REQUEST_ID = 301;

    @TestConfiguration
    static class TestConfig {
        @Bean
        @Primary
        Clock matchResponseTestClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }

        @Bean
        AtomicBoolean failAfterAuditInsert() {
            return new AtomicBoolean(false);
        }

        @Bean
        @Primary
        AuditService faultInjectableAuditService(JdbcTemplate jdbc, Clock clock, AtomicBoolean failAfterAuditInsert) {
            return new AuditService(jdbc, clock) {
                @Override
                public void record(String entityType, Long entityId, String action,
                                   String oldStatus, String newStatus, Long actorUserId, String ipAddress) {
                    super.record(entityType, entityId, action, oldStatus, newStatus, actorUserId, ipAddress);
                    if (failAfterAuditInsert.get()) {
                        throw new IllegalStateException("Simulated failure after audit insert");
                    }
                }
            };
        }
    }

    @Autowired private MatchResponseService service;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private AtomicBoolean failAfterAuditInsert;

    @BeforeEach
    void resetDatabase() {
        failAfterAuditInsert.set(false);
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
        jdbc.update("INSERT INTO users(id,email,password_hash,user_role) VALUES (?,?,?,?)",
                ADMIN_USER_ID, "admin@example.test", "hash", "ADMIN");
        jdbc.update("INSERT INTO hospitals(id,user_id,city_id,name,phone,verification_status) "
                + "SELECT ?, ?, id, 'Test Hospital', '03000000000', 'VERIFIED' FROM cities WHERE name='Lahore'",
                HOSPITAL_ID, HOSPITAL_USER_ID);
        addDonor(DONOR_1_ID, DONOR_1_USER_ID);
        addDonor(DONOR_2_ID, DONOR_2_USER_ID);
        addDonor(DONOR_3_ID, DONOR_3_USER_ID);
    }

    @Test
    void acceptUpdatesMatchRecordsAuditAndAccountsForDonationsAndReservations() {
        addRequest(REQUEST_ID, 3, "OPEN", NOW.plusSeconds(3600));
        long completedMatchId = addMatch(401, REQUEST_ID, DONOR_1_ID, "COMPLETED");
        jdbc.update("INSERT INTO donations(id,match_id,units,donated_on,verified_by) VALUES (?,?,?,?,?)",
                501, completedMatchId, 1, TODAY.minusDays(1), ADMIN_USER_ID);
        addMatch(402, REQUEST_ID, DONOR_2_ID, "ACCEPTED");
        long targetMatchId = addMatch(403, REQUEST_ID, DONOR_3_ID, "PENDING");

        MatchResponseResult result = service.accept(REQUEST_ID, DONOR_3_USER_ID, "192.0.2.10");

        assertEquals(targetMatchId, result.matchId());
        assertEquals("ACCEPTED", result.status());
        assertEquals(NOW, result.respondedAt().toInstant());
        assertEquals(3, result.unitsNeeded());
        assertEquals(1, result.completedUnits());
        assertEquals(2, result.reservedUnits());
        assertEquals(0, result.remainingCapacity());

        Map<String, Object> matchRow = freshQueryForMap("SELECT status, responded_at FROM request_matches WHERE id=?", targetMatchId);
        assertEquals("ACCEPTED", matchRow.get("STATUS"));
        assertEquals(NOW, ((OffsetDateTime) matchRow.get("RESPONDED_AT")).toInstant());
        assertEquals(0, freshQueryForObject("SELECT units_fulfilled FROM blood_requests WHERE id=?", Integer.class, REQUEST_ID));

        Map<String, Object> auditRow = freshQueryForMap(
                "SELECT entity, entity_id, action, old_value, new_value, actor_user_id, ip_address FROM audit_logs");
        assertEquals("REQUEST_MATCH", auditRow.get("ENTITY"));
        assertEquals(targetMatchId, auditRow.get("ENTITY_ID"));
        assertEquals("ACCEPT", auditRow.get("ACTION"));
        assertEquals("PENDING", auditRow.get("OLD_VALUE"));
        assertEquals("ACCEPTED", auditRow.get("NEW_VALUE"));
        assertEquals(DONOR_3_USER_ID, auditRow.get("ACTOR_USER_ID"));
        assertEquals("192.0.2.10", auditRow.get("IP_ADDRESS"));
    }

    @Test
    void acceptRejectsWithUniformConflictWithoutMutations() {
        assertThrows(BusinessRuleException.class,
                () -> service.accept(9999L, DONOR_1_USER_ID, "192.0.2.10"));

        addRequest(REQUEST_ID, 1, "OPEN", NOW.plusSeconds(3600));
        long donor1Match = addMatch(401, REQUEST_ID, DONOR_1_ID, "PENDING");
        // Donor 2 has no match on REQUEST_ID; non-donor HOSPITAL_USER_ID has no donor profile.
        assertThrows(BusinessRuleException.class, () -> service.accept(REQUEST_ID, DONOR_2_USER_ID, "192.0.2.10"));
        assertThrows(BusinessRuleException.class, () -> service.accept(REQUEST_ID, HOSPITAL_USER_ID, "192.0.2.10"));

        // Capacity exhausted by an existing ACCEPTED match.
        addMatch(402, REQUEST_ID, DONOR_3_ID, "ACCEPTED");
        assertThrows(BusinessRuleException.class, () -> service.accept(REQUEST_ID, DONOR_1_USER_ID, "192.0.2.10"));
        // Second accept of already-ACCEPTED match also returns conflict.
        assertThrows(BusinessRuleException.class, () -> service.accept(REQUEST_ID, DONOR_3_USER_ID, "192.0.2.10"));

        // Deadline reached while status is still OPEN.
        long expiredOpenReq = 302;
        addRequest(expiredOpenReq, 2, "OPEN", NOW);
        long expiredOpenMatch = addMatch(403, expiredOpenReq, DONOR_1_ID, "PENDING");
        assertThrows(BusinessRuleException.class, () -> service.accept(expiredOpenReq, DONOR_1_USER_ID, "192.0.2.10"));

        // Non-OPEN request status.
        long cancelledReq = 303;
        addRequest(cancelledReq, 2, "CANCELLED", NOW.plusSeconds(3600));
        long cancelledMatch = addMatch(404, cancelledReq, DONOR_1_ID, "PENDING");
        assertThrows(BusinessRuleException.class, () -> service.accept(cancelledReq, DONOR_1_USER_ID, "192.0.2.10"));

        assertEquals("PENDING", freshQueryForObject("SELECT status FROM request_matches WHERE id=?", String.class, donor1Match));
        assertEquals("PENDING", freshQueryForObject("SELECT status FROM request_matches WHERE id=?", String.class, expiredOpenMatch));
        assertEquals("PENDING", freshQueryForObject("SELECT status FROM request_matches WHERE id=?", String.class, cancelledMatch));
        assertEquals(0L, freshQueryForObject("SELECT COUNT(*) FROM audit_logs", Long.class));
    }

    @Test
    void declineStoresOptionalTrimmedReasonAndAuditsWithoutLeakingReasonText() {
        addRequest(REQUEST_ID, 2, "OPEN", NOW.plusSeconds(3600));
        long match1 = addMatch(401, REQUEST_ID, DONOR_1_ID, "PENDING");
        long match2 = addMatch(402, REQUEST_ID, DONOR_2_ID, "PENDING");

        MatchResponseResult withoutReason = service.decline(REQUEST_ID, DONOR_1_USER_ID, "   ", "192.0.2.10");
        MatchResponseResult withReason = service.decline(REQUEST_ID, DONOR_2_USER_ID, "  Out of town  ", "192.0.2.11");

        assertEquals("DECLINED", withoutReason.status());
        assertNull(withoutReason.declineReason());
        assertEquals("DECLINED", withReason.status());
        assertEquals("Out of town", withReason.declineReason());

        assertNull(freshQueryForObject("SELECT decline_reason FROM request_matches WHERE id=?", String.class, match1));
        assertEquals("Out of town", freshQueryForObject("SELECT decline_reason FROM request_matches WHERE id=?", String.class, match2));

        List<Map<String, Object>> audits = freshQueryForList(
                "SELECT action, old_value, new_value FROM audit_logs ORDER BY id");
        assertEquals(2, audits.size());
        for (Map<String, Object> row : audits) {
            assertEquals("DECLINE", row.get("ACTION"));
            assertEquals("PENDING", row.get("OLD_VALUE"));
            assertEquals("DECLINED", row.get("NEW_VALUE"));
        }
    }

    @Test
    void declineWorksAfterDeadlineWhilePendingAndRejectsNonPendingOffers() {
        long overdueOpenReq = 302;
        addRequest(overdueOpenReq, 2, "OPEN", NOW.minusSeconds(60));
        long pendingOverdueMatch = addMatch(401, overdueOpenReq, DONOR_1_ID, "PENDING");
        long noResponseMatch = addMatch(402, overdueOpenReq, DONOR_2_ID, "NO_RESPONSE");

        long expiredReq = 303;
        addRequest(expiredReq, 2, "EXPIRED", NOW.minusSeconds(60));
        long pendingOnExpiredMatch = addMatch(403, expiredReq, DONOR_3_ID, "PENDING");

        service.decline(overdueOpenReq, DONOR_1_USER_ID, "Busy", "192.0.2.10");
        service.decline(expiredReq, DONOR_3_USER_ID, null, "192.0.2.12");

        assertEquals("DECLINED", freshQueryForObject("SELECT status FROM request_matches WHERE id=?", String.class, pendingOverdueMatch));
        assertEquals("DECLINED", freshQueryForObject("SELECT status FROM request_matches WHERE id=?", String.class, pendingOnExpiredMatch));

        assertThrows(BusinessRuleException.class,
                () -> service.decline(overdueOpenReq, DONOR_2_USER_ID, "Too late", "192.0.2.11"));
        assertThrows(BusinessRuleException.class,
                () -> service.decline(overdueOpenReq, DONOR_1_USER_ID, "Duplicate", "192.0.2.10"));
        assertEquals("NO_RESPONSE", freshQueryForObject("SELECT status FROM request_matches WHERE id=?", String.class, noResponseMatch));
        assertEquals(2L, freshQueryForObject("SELECT COUNT(*) FROM audit_logs", Long.class));
    }

    @Test
    void concurrentAcceptsOnLastUnitAllowOnlyOneWinner() throws Exception {
        addRequest(REQUEST_ID, 1, "OPEN", NOW.plusSeconds(3600));
        addMatch(401, REQUEST_ID, DONOR_1_ID, "PENDING");
        addMatch(402, REQUEST_ID, DONOR_2_ID, "PENDING");

        List<Outcome<MatchResponseResult>> outcomes = ConcurrencyTestHarness.runConcurrently(
                () -> service.accept(REQUEST_ID, DONOR_1_USER_ID, "192.0.2.10"),
                () -> service.accept(REQUEST_ID, DONOR_2_USER_ID, "192.0.2.11"));

        long successes = outcomes.stream().filter(Outcome::isSuccess).count();
        long conflicts = outcomes.stream()
                .filter(outcome -> outcome.error() instanceof BusinessRuleException)
                .count();
        assertEquals(1, successes, "Expected exactly one winning accept");
        assertEquals(1, conflicts, "Expected exactly one 409 conflict");

        assertEquals(1L, freshQueryForObject(
                "SELECT COUNT(*) FROM request_matches WHERE request_id=? AND status='ACCEPTED'", Long.class, REQUEST_ID));
        assertEquals(1L, freshQueryForObject(
                "SELECT COUNT(*) FROM request_matches WHERE request_id=? AND status='PENDING'", Long.class, REQUEST_ID));
        assertEquals(0, freshQueryForObject("SELECT units_fulfilled FROM blood_requests WHERE id=?", Integer.class, REQUEST_ID));
        assertEquals(1L, freshQueryForObject("SELECT COUNT(*) FROM audit_logs WHERE action='ACCEPT'", Long.class));
    }

    @Test
    void blockedAcceptFailsAndNeverRevivesRequestExpiredWhileWaitingOnLock() throws Exception {
        addRequest(REQUEST_ID, 1, "OPEN", NOW.plusSeconds(3600));
        long matchId = addMatch(401, REQUEST_ID, DONOR_1_ID, "PENDING");

        CountDownLatch lockHeld = new CountDownLatch(1);
        CountDownLatch acceptEntered = new CountDownLatch(1);
        AtomicReference<Thread> acceptThreadRef = new AtomicReference<>();

        try (var executor = Executors.newFixedThreadPool(2)) {
            Future<Throwable> acceptFuture = executor.submit(() -> {
                acceptThreadRef.set(Thread.currentThread());
                assertTrue(lockHeld.await(5, TimeUnit.SECONDS));
                acceptEntered.countDown();
                try {
                    service.accept(REQUEST_ID, DONOR_1_USER_ID, "192.0.2.10");
                    return null;
                } catch (Throwable error) {
                    return error;
                }
            });

            Future<?> expiryFuture = executor.submit(() -> {
                new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                    jdbc.queryForObject("SELECT id FROM blood_requests WHERE id=? FOR UPDATE", Long.class, REQUEST_ID);
                    lockHeld.countDown();
                    try {
                        assertTrue(acceptEntered.await(5, TimeUnit.SECONDS));
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError(interrupted);
                    }
                    ConcurrencyTestHarness.awaitContendedState(acceptThreadRef.get(), Duration.ofMillis(1500));
                    jdbc.update("UPDATE blood_requests SET status='EXPIRED' WHERE id=?", REQUEST_ID);
                });
                return null;
            });

            expiryFuture.get(10, TimeUnit.SECONDS);
            Throwable acceptError = acceptFuture.get(10, TimeUnit.SECONDS);
            assertTrue(acceptError instanceof BusinessRuleException,
                    "Expected BusinessRuleException, got " + acceptError);
        }

        assertEquals("EXPIRED", freshQueryForObject("SELECT status FROM blood_requests WHERE id=?", String.class, REQUEST_ID));
        Map<String, Object> matchRow = freshQueryForMap("SELECT status, responded_at FROM request_matches WHERE id=?", matchId);
        assertEquals("PENDING", matchRow.get("STATUS"));
        assertNull(matchRow.get("RESPONDED_AT"));
        assertEquals(0L, freshQueryForObject("SELECT COUNT(*) FROM audit_logs WHERE action='ACCEPT'", Long.class));
    }

    @Test
    void failureAfterAuditInsertRollsBackMatchAndAuditTogether() {
        addRequest(REQUEST_ID, 1, "OPEN", NOW.plusSeconds(3600));
        long matchId = addMatch(401, REQUEST_ID, DONOR_1_ID, "PENDING");
        failAfterAuditInsert.set(true);

        assertThrows(IllegalStateException.class,
                () -> service.accept(REQUEST_ID, DONOR_1_USER_ID, "192.0.2.10"));

        Map<String, Object> matchRow = freshQueryForMap("SELECT status, responded_at FROM request_matches WHERE id=?", matchId);
        assertEquals("PENDING", matchRow.get("STATUS"));
        assertNull(matchRow.get("RESPONDED_AT"));
        assertEquals(0L, freshQueryForObject("SELECT COUNT(*) FROM audit_logs", Long.class));
    }

    private void addDonor(long donorId, long userId) {
        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,active) VALUES (?,?,?,?,TRUE)",
                userId, "donor" + userId + "@example.test", "hash", "DONOR");
        jdbc.update("""
                INSERT INTO donors(id,user_id,blood_group,city_id,weight_kg,date_of_birth,available)
                SELECT ?, ?, 'A+', id, 70, ?, TRUE FROM cities WHERE name='Lahore'
                """, donorId, userId, TODAY.minusYears(25));
    }

    private void addRequest(long requestId, int unitsNeeded, String status, Instant expiresAt) {
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,urgency,status,expires_at)
                VALUES (?, ?, 'A+', ?, 'NORMAL', ?, ?)
                """, requestId, HOSPITAL_ID, unitsNeeded, status, OffsetDateTime.ofInstant(expiresAt, ZoneOffset.UTC));
    }

    private long addMatch(long matchId, long requestId, long donorId, String status) {
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (?,?,?,80,?)",
                matchId, requestId, donorId, status);
        return matchId;
    }

    private <T> T freshQueryForObject(String sql, Class<T> type, Object... args) {
        return new TransactionTemplate(transactionManager)
                .execute(status -> jdbc.queryForObject(sql, type, args));
    }

    private Map<String, Object> freshQueryForMap(String sql, Object... args) {
        return new TransactionTemplate(transactionManager)
                .execute(status -> jdbc.queryForMap(sql, args));
    }

    private List<Map<String, Object>> freshQueryForList(String sql, Object... args) {
        return new TransactionTemplate(transactionManager)
                .execute(status -> jdbc.queryForList(sql, args));
    }
}
