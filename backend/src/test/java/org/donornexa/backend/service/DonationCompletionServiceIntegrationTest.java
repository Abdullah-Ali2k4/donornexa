package org.donornexa.backend.service;

import org.donornexa.backend.dto.DonationCompletionResponse;
import org.donornexa.backend.entity.Donor;
import org.donornexa.backend.exception.BusinessRuleException;
import org.donornexa.backend.repository.DonorRepository;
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
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:donation-completion;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE"
})
@Import(DonationCompletionServiceIntegrationTest.TestConfig.class)
class DonationCompletionServiceIntegrationTest {
    private static final ZoneId KARACHI = ZoneId.of("Asia/Karachi");
    private static final Instant NOW = Instant.parse("2026-06-15T12:00:00Z");
    private static final LocalDate TODAY = LocalDate.ofInstant(NOW, KARACHI);
    private static final long HOSPITAL_USER_ID = 50;
    private static final long HOSPITAL_ID = 51;
    private static final long DONOR_1_USER_ID = 1001;
    private static final long DONOR_1_ID = 201;
    private static final long DONOR_2_USER_ID = 1002;
    private static final long DONOR_2_ID = 202;
    private static final long REQUEST_ID = 301;

    @TestConfiguration
    static class TestConfig {
        @Bean
        @Primary
        Clock donationCompletionTestClock() {
            return Clock.fixed(NOW, KARACHI);
        }

        @Bean
        AtomicBoolean failAfterDonationInsert() {
            return new AtomicBoolean(false);
        }

        @Bean
        @Primary
        AuditService faultInjectableAuditService(JdbcTemplate jdbc, Clock clock, AtomicBoolean failAfterDonationInsert) {
            return new AuditService(jdbc, clock) {
                @Override
                public void record(String entityType, Long entityId, String action,
                                   String oldStatus, String newStatus, Long actorUserId, String ipAddress) {
                    super.record(entityType, entityId, action, oldStatus, newStatus, actorUserId, ipAddress);
                    if (failAfterDonationInsert.get() && "BLOOD_INVENTORY".equals(entityType)) {
                        throw new IllegalStateException("Forced failure after inventory credit");
                    }
                }
            };
        }
    }

    @Autowired private DonationCompletionService service;
    @Autowired private DonorEligibilityService eligibilityService;
    @Autowired private DonorRepository donorRepository;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private AtomicBoolean failAfterDonationInsert;

    @BeforeEach
    void resetFixtures() {
        failAfterDonationInsert.set(false);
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
                HOSPITAL_USER_ID, "hospital@example.test", "hash", "HOSPITAL");
        jdbc.update("""
                INSERT INTO hospitals(id,user_id,city_id,name,phone,verification_status)
                SELECT ?, ?, id, 'Test Hospital', '03001112222', 'VERIFIED' FROM cities WHERE name='Lahore'
                """, HOSPITAL_ID, HOSPITAL_USER_ID);
        addDonor(DONOR_1_ID, DONOR_1_USER_ID);
        addDonor(DONOR_2_ID, DONOR_2_USER_ID);
    }

    @Test
    void completeCreditsInventoryUpdatesTriggerAndFlipsFulfilledOnlyWhenUnitsCovered() {
        addRequest(REQUEST_ID, 3);
        addMatch(401, REQUEST_ID, DONOR_1_ID, "ACCEPTED");
        addMatch(402, REQUEST_ID, DONOR_2_ID, "ACCEPTED");

        Donor before = donorRepository.findAllWithUserAndCityByIdIn(List.of(DONOR_1_ID)).getFirst();
        assertTrue(eligibilityService.isEligible(before, TODAY));

        DonationCompletionResponse first = service.complete(
                REQUEST_ID, 401L, null, HOSPITAL_USER_ID, "192.0.2.10");
        assertEquals(1, first.units());
        assertEquals(1, first.unitsFulfilled());
        assertEquals("OPEN", first.requestStatus());
        assertEquals(1, first.hospitalInventoryUnits());

        assertEquals(TODAY, freshObject("SELECT last_donation_date FROM donors WHERE id=?", LocalDate.class, DONOR_1_ID));
        Donor after = donorRepository.findAllWithUserAndCityByIdIn(List.of(DONOR_1_ID)).getFirst();
        assertFalse(eligibilityService.isEligible(after, TODAY));
        assertEquals(3L, freshObject("SELECT COUNT(*) FROM audit_logs", Long.class));

        DonationCompletionResponse second = service.complete(
                REQUEST_ID, 402L, 2, HOSPITAL_USER_ID, "192.0.2.10");
        assertEquals(2, second.units());
        assertEquals(3, second.unitsFulfilled());
        assertEquals("FULFILLED", second.requestStatus());
        assertEquals(3, second.hospitalInventoryUnits());
        assertEquals("FULFILLED", freshObject("SELECT status FROM blood_requests WHERE id=?", String.class, REQUEST_ID));
        assertEquals(3, freshObject("SELECT units_available FROM blood_inventory WHERE hospital_id=? AND blood_group='A+'",
                Integer.class, HOSPITAL_ID));
        assertEquals(1L, freshObject("SELECT COUNT(*) FROM audit_logs WHERE entity='BLOOD_REQUEST' AND action='FULFILL'",
                Long.class));
    }

    @Test
    void directSqlTriggerAdvancesOnlyWhenLaterAndRollsBackWithTransaction() {
        addRequest(REQUEST_ID, 2);
        addRequest(302, 2);
        addRequest(303, 2);
        addMatch(401, REQUEST_ID, DONOR_1_ID, "ACCEPTED");
        addMatch(402, 302, DONOR_1_ID, "ACCEPTED");
        addMatch(403, 303, DONOR_1_ID, "ACCEPTED");

        jdbc.update("INSERT INTO donations(match_id,units,donated_on,verified_by) VALUES (401,1,?,?)",
                LocalDate.of(2026, 6, 10), HOSPITAL_USER_ID);
        assertEquals(LocalDate.of(2026, 6, 10),
                freshObject("SELECT last_donation_date FROM donors WHERE id=?", LocalDate.class, DONOR_1_ID));

        // Earlier date must not move last_donation_date backwards.
        jdbc.update("INSERT INTO donations(match_id,units,donated_on,verified_by) VALUES (402,1,?,?)",
                LocalDate.of(2026, 6, 1), HOSPITAL_USER_ID);
        assertEquals(LocalDate.of(2026, 6, 10),
                freshObject("SELECT last_donation_date FROM donors WHERE id=?", LocalDate.class, DONOR_1_ID));

        // Trigger update must roll back with enclosing transaction.
        assertThrows(IllegalStateException.class, () ->
                new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                    jdbc.update("INSERT INTO donations(match_id,units,donated_on,verified_by) VALUES (403,1,?,?)",
                            LocalDate.of(2026, 6, 20), HOSPITAL_USER_ID);
                    throw new IllegalStateException("Forced rollback after direct donation insert");
                }));
        assertEquals(LocalDate.of(2026, 6, 10),
                freshObject("SELECT last_donation_date FROM donors WHERE id=?", LocalDate.class, DONOR_1_ID));
    }

    @Test
    void rejectsPendingDuplicateAndExcessUnitsWithoutMutatingInventory() {
        addRequest(REQUEST_ID, 2);
        addMatch(401, REQUEST_ID, DONOR_1_ID, "PENDING");
        addMatch(402, REQUEST_ID, DONOR_2_ID, "ACCEPTED");

        assertThrows(BusinessRuleException.class,
                () -> service.complete(REQUEST_ID, 401L, 1, HOSPITAL_USER_ID, "192.0.2.10"));
        assertThrows(BusinessRuleException.class,
                () -> service.complete(REQUEST_ID, 402L, 3, HOSPITAL_USER_ID, "192.0.2.10"));

        service.complete(REQUEST_ID, 402L, 1, HOSPITAL_USER_ID, "192.0.2.10");
        assertThrows(BusinessRuleException.class,
                () -> service.complete(REQUEST_ID, 402L, 1, HOSPITAL_USER_ID, "192.0.2.10"));

        assertEquals(1L, freshObject("SELECT COUNT(*) FROM donations", Long.class));
        assertEquals(1, freshObject("SELECT units_available FROM blood_inventory WHERE hospital_id=? AND blood_group='A+'",
                Integer.class, HOSPITAL_ID));
    }

    @Test
    void concurrentCompletionsOnSameMatchAllowOnlyOneDonationAndInventoryCredit() throws Exception {
        addRequest(REQUEST_ID, 2);
        addMatch(401, REQUEST_ID, DONOR_1_ID, "ACCEPTED");

        List<Outcome<DonationCompletionResponse>> outcomes = ConcurrencyTestHarness.runConcurrently(
                () -> service.complete(REQUEST_ID, 401L, 1, HOSPITAL_USER_ID, "192.0.2.10"),
                () -> service.complete(REQUEST_ID, 401L, 1, HOSPITAL_USER_ID, "192.0.2.11"));

        assertEquals(1L, outcomes.stream().filter(Outcome::isSuccess).count());
        assertEquals(1L, outcomes.stream().filter(o -> o.error() instanceof BusinessRuleException).count());
        assertEquals(1L, freshObject("SELECT COUNT(*) FROM donations WHERE match_id=401", Long.class));
        assertEquals(1, freshObject("SELECT units_available FROM blood_inventory WHERE hospital_id=? AND blood_group='A+'",
                Integer.class, HOSPITAL_ID));
    }

    @Test
    void concurrentCompletionsOnLastUnitAllowOnlyOneWinner() throws Exception {
        addRequest(REQUEST_ID, 1);
        addMatch(401, REQUEST_ID, DONOR_1_ID, "ACCEPTED");
        addMatch(402, REQUEST_ID, DONOR_2_ID, "ACCEPTED");

        List<Outcome<DonationCompletionResponse>> outcomes = ConcurrencyTestHarness.runConcurrently(
                () -> service.complete(REQUEST_ID, 401L, 1, HOSPITAL_USER_ID, "192.0.2.10"),
                () -> service.complete(REQUEST_ID, 402L, 1, HOSPITAL_USER_ID, "192.0.2.11"));

        assertEquals(1L, outcomes.stream().filter(Outcome::isSuccess).count());
        assertEquals(1L, outcomes.stream().filter(o -> o.error() instanceof BusinessRuleException).count());
        assertEquals("FULFILLED", freshObject("SELECT status FROM blood_requests WHERE id=?", String.class, REQUEST_ID));
        assertEquals(1L, freshObject("SELECT COUNT(*) FROM donations", Long.class));

        long winningDonorId = outcomes.stream().filter(Outcome::isSuccess).findFirst().orElseThrow().value().donorId();
        long losingDonorId = winningDonorId == DONOR_1_ID ? DONOR_2_ID : DONOR_1_ID;
        assertEquals(TODAY, freshObject("SELECT last_donation_date FROM donors WHERE id=?", LocalDate.class, winningDonorId));
        assertNull(freshObject("SELECT last_donation_date FROM donors WHERE id=?", LocalDate.class, losingDonorId));
    }

    @Test
    void failureAfterInsertRollsBackDonationInventoryRequestAndTriggerTogether() {
        addRequest(REQUEST_ID, 1);
        addMatch(401, REQUEST_ID, DONOR_1_ID, "ACCEPTED");
        failAfterDonationInsert.set(true);

        assertThrows(IllegalStateException.class,
                () -> service.complete(REQUEST_ID, 401L, 1, HOSPITAL_USER_ID, "192.0.2.10"));

        assertEquals(0L, freshObject("SELECT COUNT(*) FROM donations", Long.class));
        assertEquals(0L, freshObject("SELECT COUNT(*) FROM blood_inventory", Long.class));
        assertEquals("ACCEPTED", freshObject("SELECT status FROM request_matches WHERE id=401", String.class));
        assertEquals(0, freshObject("SELECT units_fulfilled FROM blood_requests WHERE id=?", Integer.class, REQUEST_ID));
        assertEquals("OPEN", freshObject("SELECT status FROM blood_requests WHERE id=?", String.class, REQUEST_ID));
        assertNull(freshObject("SELECT last_donation_date FROM donors WHERE id=?", LocalDate.class, DONOR_1_ID));
        assertEquals(0L, freshObject("SELECT COUNT(*) FROM audit_logs", Long.class));
    }

    private void addDonor(long donorId, long userId) {
        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,active) VALUES (?,?,?,?,TRUE)",
                userId, "donor" + userId + "@example.test", "hash", "DONOR");
        jdbc.update("""
                INSERT INTO donors(id,user_id,blood_group,city_id,weight_kg,date_of_birth,available)
                SELECT ?, ?, 'A+', id, 70, ?, TRUE FROM cities WHERE name='Lahore'
                """, donorId, userId, TODAY.minusYears(25));
    }

    private void addRequest(long requestId, int unitsNeeded) {
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,urgency,status,expires_at)
                VALUES (?, ?, 'A+', ?, 'NORMAL', 'OPEN', ?)
                """, requestId, HOSPITAL_ID, unitsNeeded, OffsetDateTime.ofInstant(NOW.plusSeconds(3600), KARACHI));
    }

    private void addMatch(long matchId, long requestId, long donorId, String status) {
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (?,?,?,80,?)",
                matchId, requestId, donorId, status);
    }

    private <T> T freshObject(String sql, Class<T> type, Object... args) {
        return new TransactionTemplate(transactionManager)
                .execute(status -> jdbc.queryForObject(sql, type, args));
    }
}
