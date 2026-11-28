package org.donornexa.backend.service;

import org.donornexa.backend.dto.DemandVsSupplyPoint;
import org.donornexa.backend.dto.FulfilmentRateResponse;
import org.donornexa.backend.dto.RequestsPerWeekResponse;
import org.donornexa.backend.entity.BloodGroup;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:admin-stats-service;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE"
})
@Import(AdminStatsServiceIntegrationTest.TestConfig.class)
class AdminStatsServiceIntegrationTest {
    private static final ZoneId KARACHI = ZoneId.of("Asia/Karachi");
    private static final Instant NOW = Instant.parse("2026-06-15T12:00:00Z");

    @TestConfiguration
    static class TestConfig {
        @Bean
        @Primary
        Clock adminStatsClock() {
            return Clock.fixed(NOW, KARACHI);
        }
    }

    @Autowired private AdminStatsService service;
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

        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,active) VALUES (10,'h@test','h','HOSPITAL',TRUE)");
        jdbc.update("""
                INSERT INTO hospitals(id,user_id,city_id,name,phone,verification_status)
                SELECT 11, 10, id, 'Hosp One', '03001111111', 'VERIFIED' FROM cities WHERE name='Lahore'
                """);
        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,active) VALUES (20,'d1@test','h','DONOR',TRUE)");
        jdbc.update("""
                INSERT INTO donors(id,user_id,blood_group,city_id,weight_kg,date_of_birth,available)
                SELECT 21, 20, 'O-', id, 70, ?, TRUE FROM cities WHERE name='Lahore'
                """, LocalDate.of(1995, 1, 1));
        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,active) VALUES (22,'d2@test','h','DONOR',TRUE)");
        jdbc.update("""
                INSERT INTO donors(id,user_id,blood_group,city_id,weight_kg,date_of_birth,available)
                SELECT 23, 22, 'O-', id, 70, ?, TRUE FROM cities WHERE name='Lahore'
                """, LocalDate.of(1995, 1, 1));
    }

    @Test
    void requestsPerWeekZeroFillsAndSplitsKarachiWeeksAndYearBoundary() {
        // Sunday 2025-12-28 23:30+05:00 -> week of 2025-12-22
        OffsetDateTime sunNight = OffsetDateTime.of(2025, 12, 28, 23, 30, 0, 0, ZoneOffset.of("+05:00"));
        // Monday 2025-12-29 00:30+05:00 -> week of 2025-12-29 (spans Dec/Jan boundary)
        OffsetDateTime monMorning = OffsetDateTime.of(2025, 12, 29, 0, 30, 0, 0, ZoneOffset.of("+05:00"));
        // 2026-01-12 -> week of 2026-01-12 (leaving 2026-01-05 zero-filled)
        OffsetDateTime midJan = OffsetDateTime.of(2026, 1, 14, 10, 0, 0, 0, ZoneOffset.of("+05:00"));
        OffsetDateTime expires = OffsetDateTime.ofInstant(NOW.plusSeconds(3600), KARACHI);

        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,urgency,status,expires_at,created_at)
                VALUES (100,11,'A+',1,'NORMAL','OPEN',?,?)
                """, expires, sunNight);
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,urgency,status,expires_at,created_at)
                VALUES (101,11,'B+',1,'URGENT','CANCELLED',?,?)
                """, expires, monMorning);
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,urgency,status,expires_at,created_at)
                VALUES (102,11,'O-',2,'CRITICAL','FULFILLED',?,?)
                """, expires, midJan);

        RequestsPerWeekResponse response = service.getRequestsPerWeek(
                LocalDate.of(2025, 12, 22), LocalDate.of(2026, 1, 18));

        assertEquals(3L, response.totalRequests());
        assertEquals(4, response.weeks().size());
        assertEquals(LocalDate.of(2025, 12, 22), response.weeks().get(0).weekStart());
        assertEquals(1L, response.weeks().get(0).requestCount());
        assertEquals(LocalDate.of(2025, 12, 29), response.weeks().get(1).weekStart());
        assertEquals(1L, response.weeks().get(1).requestCount());
        assertEquals(LocalDate.of(2026, 1, 5), response.weeks().get(2).weekStart());
        assertEquals(0L, response.weeks().get(2).requestCount());
        assertEquals(LocalDate.of(2026, 1, 12), response.weeks().get(3).weekStart());
        assertEquals(1L, response.weeks().get(3).requestCount());
    }

    @Test
    void demandVsSupplyCoversAllEightGroupsWithoutCompatibilityDoubleCounting() {
        OffsetDateTime future = OffsetDateTime.ofInstant(NOW.plusSeconds(3600), KARACHI);

        // O- stock = 5 units (compatible with all 8 groups, must only show on O-)
        jdbc.update("INSERT INTO blood_inventory(hospital_id,blood_group,units_available) VALUES (11,'O-',5)");
        // Open O- request needing 4 units with 1 completed donation -> outstanding demand = 3
        // Accepted (uncompleted) reservation must NOT reduce demand.
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,units_fulfilled,urgency,status,expires_at)
                VALUES (100,11,'O-',4,1,'CRITICAL','OPEN',?)
                """, future);
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (200,100,21,95.0,'COMPLETED')");
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (201,100,23,90.0,'ACCEPTED')");
        jdbc.update("INSERT INTO donations(id,match_id,units,donated_on,verified_by) VALUES (300,200,1,?,10)",
                LocalDate.of(2026, 6, 15));

        List<DemandVsSupplyPoint> points = service.getDemandVsSupply();
        assertEquals(8, points.size());

        DemandVsSupplyPoint oMinus = points.stream()
                .filter(p -> p.bloodGroup() == BloodGroup.O_NEGATIVE)
                .findFirst().orElseThrow();
        assertEquals(3L, oMinus.demandUnits());
        assertEquals(5L, oMinus.supplyUnits());

        // All other 7 groups must report 0 demand and 0 supply (no compatibility expansion)
        points.stream()
                .filter(p -> p.bloodGroup() != BloodGroup.O_NEGATIVE)
                .forEach(p -> {
                    assertEquals(0L, p.demandUnits(), p.bloodGroup().value());
                    assertEquals(0L, p.supplyUnits(), p.bloodGroup().value());
                });
    }

    @Test
    void fulfilmentRateIsUnitWeightedIncludesExpiredAndReturnsNoDataWhenEmpty() {
        LocalDate from = LocalDate.of(2026, 6, 1);
        LocalDate to = LocalDate.of(2026, 6, 30);

        FulfilmentRateResponse empty = service.getFulfilmentRate(from, to);
        assertFalse(empty.hasData());
        assertNull(empty.fulfilmentPct());
        assertEquals("No data", empty.message());

        OffsetDateTime created = OffsetDateTime.of(2026, 6, 10, 12, 0, 0, 0, ZoneOffset.of("+05:00"));
        OffsetDateTime expires = created.plusHours(4);

        // Request 1: 1 unit needed, 1 completed (FULFILLED)
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,units_fulfilled,urgency,status,expires_at,created_at)
                VALUES (100,11,'A+',1,1,'NORMAL','FULFILLED',?,?)
                """, expires, created);
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (200,100,21,90,'COMPLETED')");
        jdbc.update("INSERT INTO donations(id,match_id,units,donated_on,verified_by) VALUES (300,200,1,?,10)",
                LocalDate.of(2026, 6, 10));

        // Request 2: 9 units needed, 4 completed (EXPIRED)
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,units_fulfilled,urgency,status,expires_at,created_at)
                VALUES (101,11,'B+',9,4,'URGENT','EXPIRED',?,?)
                """, expires, created);
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (201,101,23,88,'COMPLETED')");
        jdbc.update("INSERT INTO donations(id,match_id,units,donated_on,verified_by) VALUES (301,201,4,?,10)",
                LocalDate.of(2026, 6, 10));

        // Cancelled request reported separately, excluded from fulfilment denominator
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,units_fulfilled,urgency,status,expires_at,created_at)
                VALUES (102,11,'O+',5,0,'NORMAL','CANCELLED',?,?)
                """, expires, created);

        FulfilmentRateResponse rate = service.getFulfilmentRate(from, to);
        assertTrue(rate.hasData());
        assertEquals(new BigDecimal("50.00"), rate.fulfilmentPct());
        assertEquals(2L, rate.cohortRequests());
        assertEquals(1L, rate.cancelledRequests());
        assertEquals(10L, rate.totalRequestedUnits());
        assertEquals(5L, rate.totalCompletedUnits());
    }

    @Test
    void invalidDateRangeIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> service.getRequestsPerWeek(LocalDate.of(2026, 6, 10), LocalDate.of(2026, 6, 1)));
    }
}
