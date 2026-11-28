package org.donornexa.backend.repository;

import org.donornexa.backend.repository.ReportQueryRepository.AuditActorRow;
import org.donornexa.backend.repository.ReportQueryRepository.BloodGroupFulfilmentAggregate;
import org.donornexa.backend.repository.ReportQueryRepository.DonorDonationHistoryRow;
import org.donornexa.backend.repository.ReportQueryRepository.RequestFulfilmentSummary;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:report-queries;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE"
})
class ReportQueryRepositoryIntegrationTest {

    @Autowired private ReportQueryRepository repository;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DataSource dataSource;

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

        jdbc.update("INSERT INTO users(id,name,email,password_hash,user_role,active) VALUES (10,'City Hospital Staff','hosp@test','h','HOSPITAL',TRUE)");
        jdbc.update("""
                INSERT INTO hospitals(id,user_id,city_id,name,phone,verification_status)
                SELECT 11, 10, id, 'Lahore Medical', '03001112222', 'VERIFIED' FROM cities WHERE name='Lahore'
                """);
        jdbc.update("INSERT INTO users(id,name,email,password_hash,user_role,active) VALUES (20,'Ali Donor','donor1@test','h','DONOR',TRUE)");
        jdbc.update("""
                INSERT INTO donors(id,user_id,blood_group,city_id,weight_kg,date_of_birth,available)
                SELECT 21, 20, 'O-', id, 70, ?, TRUE FROM cities WHERE name='Lahore'
                """, LocalDate.of(1995, 2, 1));
        jdbc.update("INSERT INTO users(id,name,email,password_hash,user_role,active) VALUES (22,'Sara Donor','donor2@test','h','DONOR',TRUE)");
        jdbc.update("""
                INSERT INTO donors(id,user_id,blood_group,city_id,weight_kg,date_of_birth,available)
                SELECT 23, 22, 'A+', id, 65, ?, TRUE FROM cities WHERE name='Karachi'
                """, LocalDate.of(1997, 8, 12));
    }

    @Test
    void viewExistsInInformationSchemaAndFlywayReapplyIsIdempotent() {
        Integer viewCount = jdbc.queryForObject("""
                SELECT COUNT(*)
                FROM information_schema.views
                WHERE table_schema = 'PUBLIC'
                  AND UPPER(table_name) = 'V_REQUEST_FULFILMENT'
                """, Integer.class);
        assertEquals(1, viewCount);

        var result = Flyway.configure().dataSource(dataSource).load().migrate();
        assertEquals(0, result.migrationsExecuted);
    }

    @Test
    void viewTracksZeroPartialAndFullDonationsAndGroupAggregates() {
        OffsetDateTime created = OffsetDateTime.of(2026, 6, 10, 10, 0, 0, 0, ZoneOffset.of("+05:00"));
        OffsetDateTime expires = created.plusHours(6);

        // Request 100: 0 completed units, 1 pending match
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,units_fulfilled,urgency,status,expires_at,created_at)
                VALUES (100,11,'B+',3,0,'NORMAL','OPEN',?,?)
                """, expires, created);
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (200,100,21,80.0,'PENDING')");

        // Request 101: partial (2 of 4 units) with 1 completed + 1 accepted
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,units_fulfilled,urgency,status,expires_at,created_at)
                VALUES (101,11,'A+',4,2,'URGENT','OPEN',?,?)
                """, expires, created.plusMinutes(10));
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (201,101,21,90.0,'COMPLETED')");
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (202,101,23,85.0,'ACCEPTED')");
        jdbc.update("INSERT INTO donations(id,match_id,units,donated_on,verified_by) VALUES (301,201,2,?,10)",
                LocalDate.of(2026, 6, 10));

        // Request 102: full (2 of 2 units)
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,units_fulfilled,urgency,status,expires_at,created_at)
                VALUES (102,11,'A+',2,2,'CRITICAL','FULFILLED',?,?)
                """, expires, created.plusMinutes(20));
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (203,102,23,95.0,'COMPLETED')");
        jdbc.update("INSERT INTO donations(id,match_id,units,donated_on,verified_by) VALUES (302,203,2,?,10)",
                LocalDate.of(2026, 6, 11));

        RequestFulfilmentSummary zero = repository.findRequestFulfilmentById(100L).orElseThrow();
        assertEquals(0, zero.donatedUnits());
        assertEquals(3, zero.remainingUnits());
        assertEquals(new BigDecimal("0.00"), zero.fulfilmentPct());
        assertEquals(1L, zero.totalMatches());
        assertEquals(0L, zero.donationCount());
        assertNull(zero.lastDonatedOn());

        RequestFulfilmentSummary partial = repository.findRequestFulfilmentById(101L).orElseThrow();
        assertEquals(2, partial.donatedUnits());
        assertEquals(2, partial.remainingUnits());
        assertEquals(new BigDecimal("50.00"), partial.fulfilmentPct());
        assertEquals(2L, partial.totalMatches());
        assertEquals(1L, partial.acceptedMatches());
        assertEquals(1L, partial.completedMatches());
        assertEquals(LocalDate.of(2026, 6, 10), partial.lastDonatedOn());

        RequestFulfilmentSummary full = repository.findRequestFulfilmentById(102L).orElseThrow();
        assertEquals(2, full.donatedUnits());
        assertEquals(0, full.remainingUnits());
        assertEquals(new BigDecimal("100.00"), full.fulfilmentPct());

        List<BloodGroupFulfilmentAggregate> byGroup = repository.summarizeFulfilmentByBloodGroup();
        assertEquals(2, byGroup.size());
        assertEquals("A+", byGroup.get(0).bloodGroup());
        assertEquals(2L, byGroup.get(0).requestCount());
        assertEquals(6L, byGroup.get(0).totalUnitsNeeded());
        assertEquals(4L, byGroup.get(0).totalDonatedUnits());
        assertEquals(1L, byGroup.get(0).fulfilledRequestCount());
    }

    @Test
    void donorDonationHistoryReturnsOnlyTargetDonorNewestFirst() {
        OffsetDateTime created = OffsetDateTime.of(2026, 6, 1, 9, 0, 0, 0, ZoneOffset.of("+05:00"));
        OffsetDateTime expires = created.plusDays(1);

        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,units_fulfilled,urgency,status,expires_at,created_at)
                VALUES (100,11,'O-',1,1,'URGENT','FULFILLED',?,?)
                """, expires, created);
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,units_fulfilled,urgency,status,expires_at,created_at)
                VALUES (101,11,'A+',2,2,'NORMAL','FULFILLED',?,?)
                """, expires, created.plusDays(5));

        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (200,100,21,90.0,'COMPLETED')");
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (201,101,21,88.0,'COMPLETED')");
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (202,101,23,82.0,'COMPLETED')");

        jdbc.update("INSERT INTO donations(id,match_id,units,donated_on,verified_by) VALUES (300,200,1,?,10)",
                LocalDate.of(2026, 6, 1));
        jdbc.update("INSERT INTO donations(id,match_id,units,donated_on,verified_by) VALUES (301,201,1,?,10)",
                LocalDate.of(2026, 6, 10));
        jdbc.update("INSERT INTO donations(id,match_id,units,donated_on,verified_by) VALUES (302,202,1,?,10)",
                LocalDate.of(2026, 6, 12));

        List<DonorDonationHistoryRow> history = repository.findDonorDonationHistory(21L);
        assertEquals(2, history.size());
        assertEquals(LocalDate.of(2026, 6, 10), history.get(0).donatedOn());
        assertEquals(LocalDate.of(2026, 6, 1), history.get(1).donatedOn());
        assertEquals("Lahore Medical", history.get(0).hospitalName());
        assertEquals("Lahore", history.get(0).cityName());
        assertEquals("City Hospital Staff", history.get(0).verifiedByDisplay());
    }

    @Test
    void auditActorLookupPreservesSystemNullActorRowsAlongsideHumanRows() {
        OffsetDateTime t1 = OffsetDateTime.of(2026, 6, 10, 12, 0, 0, 0, ZoneOffset.of("+05:00"));
        OffsetDateTime t2 = t1.plusMinutes(5);

        jdbc.update("""
                INSERT INTO audit_logs(id,actor_user_id,entity,entity_id,action,old_value,new_value,occurred_at)
                VALUES (1,10,'BLOOD_REQUEST',100,'CREATE',NULL,'OPEN',?)
                """, t1);
        jdbc.update("""
                INSERT INTO audit_logs(id,actor_user_id,entity,entity_id,action,old_value,new_value,occurred_at)
                VALUES (2,NULL,'BLOOD_REQUEST',100,'AUTO_EXPIRE','OPEN','EXPIRED',?)
                """, t2);

        List<AuditActorRow> rows = repository.findAuditTrailWithActors(10);
        assertEquals(2, rows.size());
        assertNull(rows.get(0).actorUserId());
        assertEquals("SYSTEM", rows.get(0).actorDisplay());
        assertEquals("AUTO_EXPIRE", rows.get(0).action());
        assertEquals("OPEN", rows.get(0).oldValue());
        assertEquals("EXPIRED", rows.get(0).newValue());

        assertEquals(10L, rows.get(1).actorUserId());
        assertEquals("City Hospital Staff", rows.get(1).actorDisplay());
        assertEquals("HOSPITAL", rows.get(1).actorRole());
        assertTrue(rows.stream().anyMatch(r -> r.actorUserId() == null));
    }
}
