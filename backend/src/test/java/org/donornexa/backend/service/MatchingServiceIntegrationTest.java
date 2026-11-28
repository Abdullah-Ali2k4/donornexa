package org.donornexa.backend.service;

import org.donornexa.backend.entity.BloodGroup;
import org.donornexa.backend.exception.BusinessRuleException;
import org.donornexa.backend.repository.MatchingRepository;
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
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:matching-service;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "donornexa.matching.standard-limit=2",
        "donornexa.matching.critical-limit=4"
})
@Import(MatchingServiceIntegrationTest.TimeConfig.class)
class MatchingServiceIntegrationTest {
    private static final Instant NOW = Instant.parse("2026-06-15T12:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 6, 15);
    private static final long HOSPITAL_USER_ID = 50;
    private static final long HOSPITAL_ID = 51;
    private static final long REQUEST_ID = 301;

    @TestConfiguration
    static class TimeConfig {
        @Bean
        @Primary
        Clock matchingTestClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }

    @Autowired private MatchingService service;
    @Autowired private MatchingRepository repository;
    @Autowired private JdbcTemplate jdbc;

    @BeforeEach
    void resetDatabase() {
        jdbc.update("DELETE FROM audit_logs");
        jdbc.update("DELETE FROM notifications");
        jdbc.update("DELETE FROM donations");
        jdbc.update("DELETE FROM request_matches");
        jdbc.update("DELETE FROM blood_requests");
        jdbc.update("DELETE FROM blood_inventory");
        jdbc.update("DELETE FROM hospitals");
        jdbc.update("DELETE FROM donors");
        jdbc.update("DELETE FROM users");
        jdbc.update("INSERT INTO users(id,email,password_hash,user_role) VALUES "
                + "(50,'hospital@example.test','hash','HOSPITAL')");
        jdbc.update("INSERT INTO hospitals(id,user_id,city_id,name,phone) "
                + "SELECT ?, ?, id, 'Test Hospital', '03000000000' FROM cities WHERE name='Lahore'",
                HOSPITAL_ID, HOSPITAL_USER_ID);
    }

    @Test
    void compatibilityQueryMatchesAllSixtyFourDirectedPairsInSeedData() {
        String[] groups = {"A+", "A-", "B+", "B-", "AB+", "AB-", "O+", "O-"};
        for (int i = 0; i < groups.length; i++) {
            addDonor(200 + i, 1000 + i, groups[i], "Lahore", null, true, true);
        }
        Map<String, Set<String>> expected = Map.of(
                "O-", Set.of("O-", "O+", "A-", "A+", "B-", "B+", "AB-", "AB+"),
                "O+", Set.of("O+", "A+", "B+", "AB+"),
                "A-", Set.of("A-", "A+", "AB-", "AB+"),
                "A+", Set.of("A+", "AB+"),
                "B-", Set.of("B-", "B+", "AB-", "AB+"),
                "B+", Set.of("B+", "AB+"),
                "AB-", Set.of("AB-", "AB+"),
                "AB+", Set.of("AB+"));

        int checkedPairs = 0;
        for (String recipient : groups) {
            Set<String> actualDonors = repository.findCompatibleDonorIds(BloodGroup.fromValue(recipient)).stream()
                    .map(id -> jdbc.queryForObject("SELECT blood_group FROM donors WHERE id=?", String.class, id))
                    .collect(java.util.stream.Collectors.toSet());
            for (String donor : groups) {
                assertEquals(expected.get(donor).contains(recipient), actualDonors.contains(donor),
                        donor + " donating to " + recipient);
                checkedPairs++;
            }
        }
        assertEquals(64, checkedPairs);
    }

    @Test
    void ranksWithOneFinalRoundingAndIgnoresPendingAndWithdrawnHistory() {
        addDonor(201, 1001, "A+", "Lahore", TODAY.minusDays(94), true, true);
        String[] resolvedStatuses = {"ACCEPTED", "ACCEPTED", "NO_RESPONSE", "NO_RESPONSE", "NO_RESPONSE",
                "NO_RESPONSE", "NO_RESPONSE", "PENDING", "WITHDRAWN"};
        for (int i = 0; i < resolvedStatuses.length; i++) {
            addRequest(600 + i, "A+", "NORMAL", "OPEN", NOW.plusSeconds(3600));
            jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES(?,?,?,?,?)",
                    700 + i, 600 + i, 201, 70, resolvedStatuses[i]);
        }
        addRequest(REQUEST_ID, "A+", "NORMAL", "OPEN", NOW.plusSeconds(3600));

        var result = service.matchAndNotify(REQUEST_ID, HOSPITAL_USER_ID, "192.0.2.10");

        assertEquals(1, result.size());
        assertEquals(201, result.getFirst().donorId());
        assertEquals("79.7302", result.getFirst().score().toPlainString());
        assertEquals(1, count("request_matches", "request_id", REQUEST_ID));
        assertEquals(1, count("notifications", "user_id", 1001));
        assertEquals(1, count("audit_logs", "entity_id", jdbc.queryForObject(
                "SELECT id FROM request_matches WHERE request_id=?", Long.class, REQUEST_ID)));
    }

    @Test
    void criticalRequestUsesLargerConfiguredPoolAndStableDonorIdTieBreak() {
        for (int i = 0; i < 5; i++) {
            addDonor(201 + i, 1001 + i, "A+", "Lahore", null, true, true);
        }
        addRequest(REQUEST_ID, "A+", "NORMAL", "OPEN", NOW.plusSeconds(3600));
        addRequest(302, "A+", "CRITICAL", "OPEN", NOW.plusSeconds(3600));

        var standard = service.matchAndNotify(REQUEST_ID, HOSPITAL_USER_ID, "192.0.2.10");
        var critical = service.matchAndNotify(302, HOSPITAL_USER_ID, "192.0.2.10");

        assertEquals(List.of(201L, 202L), standard.stream().map(MatchingRepository.MatchScore::donorId).toList());
        assertEquals(List.of(201L, 202L, 203L, 204L),
                critical.stream().map(MatchingRepository.MatchScore::donorId).toList());
        assertTrue(critical.size() > standard.size());
        assertEquals("92.5000", critical.getFirst().score().toPlainString());
    }

    @Test
    void excludesUnavailableAndInactiveDonorsAndAwardsCityBonus() {
        addDonor(201, 1001, "A+", "Lahore", null, true, true);
        addDonor(202, 1002, "A+", "Karachi", null, true, true);
        addDonor(203, 1003, "A+", "Lahore", null, true, false);
        addDonor(204, 1004, "A+", "Lahore", null, false, true);
        addRequest(REQUEST_ID, "A+", "NORMAL", "OPEN", NOW.plusSeconds(3600));

        var result = service.matchAndNotify(REQUEST_ID, HOSPITAL_USER_ID, "192.0.2.10");
        var scores = result.stream().collect(java.util.stream.Collectors.toMap(
                MatchingRepository.MatchScore::donorId, MatchingRepository.MatchScore::score));

        assertEquals(Set.of(201L, 202L), scores.keySet());
        assertEquals("92.5000", scores.get(201L).toPlainString());
        assertEquals("67.5000", scores.get(202L).toPlainString());
    }

    @Test
    void rejectsRequestAtItsDeadlineWithoutCreatingOffers() {
        addDonor(201, 1001, "A+", "Lahore", null, true, true);
        addRequest(REQUEST_ID, "A+", "NORMAL", "OPEN", NOW);

        assertThrows(BusinessRuleException.class,
                () -> service.matchAndNotify(REQUEST_ID, HOSPITAL_USER_ID, "192.0.2.10"));
        assertEquals(0, count("request_matches", "request_id", REQUEST_ID));
        assertEquals(0, count("notifications", "user_id", 1001));
    }

    @Test
    void replayReturnsExistingBatchWithoutDuplicatingWrites() {
        addDonor(201, 1001, "A+", "Lahore", null, true, true);
        addRequest(REQUEST_ID, "A+", "NORMAL", "OPEN", NOW.plusSeconds(3600));

        var first = service.matchAndNotify(REQUEST_ID, HOSPITAL_USER_ID, "192.0.2.10");
        var replay = service.matchAndNotify(REQUEST_ID, HOSPITAL_USER_ID, "192.0.2.10");

        assertEquals(first, replay);
        assertEquals(1, count("request_matches", "request_id", REQUEST_ID));
        assertEquals(1, count("notifications", "user_id", 1001));
        assertEquals(1, count("audit_logs", "entity", "REQUEST_MATCH"));
    }

    @Test
    void matchNotificationAndAuditRollBackTogetherWhenAuditContextIsInvalid() {
        addDonor(201, 1001, "A+", "Lahore", null, true, true);
        addRequest(REQUEST_ID, "A+", "NORMAL", "OPEN", NOW.plusSeconds(3600));

        assertThrows(IllegalArgumentException.class,
                () -> service.matchAndNotify(REQUEST_ID, null, "192.0.2.10"));

        assertEquals(0, count("request_matches", "request_id", REQUEST_ID));
        assertEquals(0, count("notifications", "user_id", 1001));
        assertEquals(0, count("audit_logs", "entity", "REQUEST_MATCH"));
    }

    @Test
    void concurrentCallsForOneRequestSerializeAndCreateOnlyOneBatch() throws Exception {
        for (int i = 0; i < 3; i++) {
            addDonor(201 + i, 1001 + i, "A+", "Lahore", null, true, true);
        }
        addRequest(REQUEST_ID, "A+", "NORMAL", "OPEN", NOW.plusSeconds(3600));
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> {
                start.await();
                return service.matchAndNotify(REQUEST_ID, HOSPITAL_USER_ID, "192.0.2.10");
            });
            var second = executor.submit(() -> {
                start.await();
                return service.matchAndNotify(REQUEST_ID, HOSPITAL_USER_ID, "192.0.2.11");
            });
            start.countDown();

            var firstResult = first.get(10, TimeUnit.SECONDS);
            var secondResult = second.get(10, TimeUnit.SECONDS);
            assertEquals(firstResult, secondResult);
        }
        assertEquals(2, count("request_matches", "request_id", REQUEST_ID));
        assertEquals(2, count("notifications", "user_id", 1001)
                + count("notifications", "user_id", 1002)
                + count("notifications", "user_id", 1003));
        assertEquals(2, count("audit_logs", "entity", "REQUEST_MATCH"));
    }

    private void addDonor(long donorId, long userId, String group, String city, LocalDate lastDonation,
                          boolean active, boolean available) {
        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,active) VALUES(?,?,?,?,?)",
                userId, "donor" + userId + "@example.test", "hash", "DONOR", active);
        Long cityId = jdbc.queryForObject("SELECT id FROM cities WHERE name=?", Long.class, city);
        jdbc.update("""
                INSERT INTO donors(id,user_id,blood_group,city_id,weight_kg,date_of_birth,available,last_donation_date)
                VALUES(?,?,?,?,?,?,?,?)
                """, donorId, userId, group, cityId, 70, TODAY.minusYears(30), available, lastDonation);
    }

    private void addRequest(long requestId, String group, String urgency, String status, Instant expiresAt) {
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,urgency,status,expires_at)
                VALUES(?,?,?,?,?,?,?)
                """, requestId, HOSPITAL_ID, group, 2, urgency, status, OffsetDateTime.ofInstant(expiresAt, ZoneOffset.UTC));
    }

    private long count(String table, String column, Object value) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE " + column + "=?", Long.class, value);
    }
}
