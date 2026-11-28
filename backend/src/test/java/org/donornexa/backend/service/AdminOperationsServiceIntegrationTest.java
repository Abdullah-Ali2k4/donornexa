package org.donornexa.backend.service;

import org.donornexa.backend.dto.AdminOperationDtos.CityMutationRequest;
import org.donornexa.backend.dto.AdminOperationDtos.HospitalVerificationResponse;
import org.donornexa.backend.dto.AdminOperationDtos.UserBlockStatusResponse;
import org.donornexa.backend.dto.CityResponse;
import org.donornexa.backend.dto.CreateBloodRequestRequest;
import org.donornexa.backend.entity.BloodGroup;
import org.donornexa.backend.entity.Donor;
import org.donornexa.backend.entity.Urgency;
import org.donornexa.backend.exception.BusinessRuleException;
import org.donornexa.backend.repository.DonorRepository;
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
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:admin-ops-service;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE"
})
@Import(AdminOperationsServiceIntegrationTest.TestConfig.class)
class AdminOperationsServiceIntegrationTest {
    private static final ZoneId KARACHI = ZoneId.of("Asia/Karachi");
    private static final Instant NOW = Instant.parse("2026-06-15T12:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 6, 15);
    private static final long ADMIN_USER_ID = 1L;
    private static final long OTHER_ADMIN_USER_ID = 2L;
    private static final long HOSP_USER_ID = 10L;
    private static final long HOSP_ID = 11L;
    private static final long DONOR_USER_ID = 20L;
    private static final long DONOR_ID = 21L;

    @TestConfiguration
    static class TestConfig {
        @Bean
        @Primary
        Clock adminOpsClock() {
            return Clock.fixed(NOW, KARACHI);
        }

        @Bean
        AtomicBoolean failAdminOpsAudit() {
            return new AtomicBoolean(false);
        }

        @Bean
        @Primary
        AuditService faultInjectableAdminOpsAudit(
                JdbcTemplate jdbc, Clock clock, AtomicBoolean failAdminOpsAudit) {
            return new AuditService(jdbc, clock) {
                @Override
                public void record(String entityType, Long entityId, String action,
                                   String oldStatus, String newStatus, Long actorUserId, String ipAddress) {
                    super.record(entityType, entityId, action, oldStatus, newStatus, actorUserId, ipAddress);
                    if (failAdminOpsAudit.get()) {
                        throw new IllegalStateException("Forced audit failure");
                    }
                }
            };
        }
    }

    @Autowired private AdminOperationsService service;
    @Autowired private BloodRequestService bloodRequestService;
    @Autowired private MatchResponseService matchResponseService;
    @Autowired private ContactRevealService contactRevealService;
    @Autowired private DonorEligibilityService eligibilityService;
    @Autowired private DonorRepository donorRepository;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private AtomicBoolean failAdminOpsAudit;

    @BeforeEach
    void resetFixtures() {
        failAdminOpsAudit.set(false);
        jdbc.update("DELETE FROM system_settings");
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
                ADMIN_USER_ID, "admin1@test", "hash", "ADMIN");
        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,active) VALUES (?,?,?,?,TRUE)",
                OTHER_ADMIN_USER_ID, "admin2@test", "hash", "ADMIN");

        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,active) VALUES (?,?,?,?,TRUE)",
                HOSP_USER_ID, "hosp@test", "hash", "HOSPITAL");
        jdbc.update("""
                INSERT INTO hospitals(id,user_id,city_id,name,phone,verification_status,trust_score)
                SELECT ?, ?, id, 'City Hospital', '03001112222', 'PENDING', 100 FROM cities WHERE name='Lahore'
                """, HOSP_ID, HOSP_USER_ID);

        jdbc.update("INSERT INTO users(id,name,email,password_hash,user_role,active) VALUES (?,?,?,?,?,TRUE)",
                DONOR_USER_ID, "Ali Donor", "donor@test", "hash", "DONOR");
        jdbc.update("""
                INSERT INTO donors(id,user_id,blood_group,city_id,weight_kg,date_of_birth,available,phone,last_donation_date)
                SELECT ?, ?, 'A+', id, 70, ?, TRUE, '03005554444', ? FROM cities WHERE name='Lahore'
                """, DONOR_ID, DONOR_USER_ID, TODAY.minusYears(26), TODAY.minusDays(60));
    }

    @Test
    void verifyAndRejectControlHospitalRequestCreationAndRecordAuditRows() {
        HospitalVerificationResponse verified = service.verifyHospital(HOSP_ID, ADMIN_USER_ID, "192.0.2.1");
        assertEquals("VERIFIED", verified.verificationStatus());
        assertNull(verified.rejectionReason());

        var created = bloodRequestService.create(
                new CreateBloodRequestRequest(
                        BloodGroup.A_POSITIVE, 2, Urgency.NORMAL,
                        OffsetDateTime.ofInstant(NOW.plusSeconds(3600), KARACHI), null, null),
                HOSP_USER_ID, "192.0.2.2");
        assertEquals("OPEN", created.status());

        HospitalVerificationResponse rejected = service.rejectHospital(
                HOSP_ID, "  Invalid licence scan  ", ADMIN_USER_ID, "192.0.2.1");
        assertEquals("REJECTED", rejected.verificationStatus());
        assertEquals("Invalid licence scan", rejected.rejectionReason());
        assertEquals("Invalid licence scan", jdbc.queryForObject(
                "SELECT rejection_reason FROM hospitals WHERE id=?", String.class, HOSP_ID));

        assertEquals(1L, jdbc.queryForObject(
                "SELECT COUNT(*) FROM audit_logs WHERE entity='HOSPITAL' AND entity_id=? AND action='VERIFY'",
                Long.class, HOSP_ID));
        assertEquals(1L, jdbc.queryForObject(
                "SELECT COUNT(*) FROM audit_logs WHERE entity='HOSPITAL' AND entity_id=? AND action='REJECT'",
                Long.class, HOSP_ID));
    }

    @Test
    void blockingDonorWithdrawsPendingAndAcceptedReleasesCapacityPreservesCompletedAndBlocksReveal() {
        jdbc.update("UPDATE hospitals SET verification_status='VERIFIED' WHERE id=?", HOSP_ID);
        OffsetDateTime future = OffsetDateTime.ofInstant(NOW.plusSeconds(7200), KARACHI);

        // Request 1: capacity 1, donor has ACCEPTED reservation -> block frees slot
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,units_fulfilled,urgency,status,expires_at)
                VALUES (100,?,'A+',1,0,'URGENT','OPEN',?)
                """, HOSP_ID, future);
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (200,100,?,90.0,'ACCEPTED')",
                DONOR_ID);

        // Request 2: donor has PENDING offer -> becomes WITHDRAWN (not NO_RESPONSE)
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,units_fulfilled,urgency,status,expires_at)
                VALUES (101,?,'A+',1,0,'NORMAL','OPEN',?)
                """, HOSP_ID, future);
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (201,101,?,85.0,'PENDING')",
                DONOR_ID);

        // Request 3: completed donation & inventory stay intact
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,units_fulfilled,urgency,status,expires_at)
                VALUES (102,?,'A+',1,1,'NORMAL','FULFILLED',?)
                """, HOSP_ID, future);
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (202,102,?,95.0,'COMPLETED')",
                DONOR_ID);
        jdbc.update("INSERT INTO donations(id,match_id,units,donated_on,verified_by) VALUES (300,202,1,?,?)",
                TODAY.minusDays(60), HOSP_USER_ID);
        jdbc.update("INSERT INTO blood_inventory(hospital_id,blood_group,units_available) VALUES (?,'A+',1)", HOSP_ID);

        // Add second donor so we can verify capacity on Request 100 was truly freed
        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,active) VALUES (30,'d2@test','h','DONOR',TRUE)");
        jdbc.update("""
                INSERT INTO donors(id,user_id,blood_group,city_id,weight_kg,date_of_birth,available)
                SELECT 31, 30, 'A+', id, 70, ?, TRUE FROM cities WHERE name='Lahore'
                """, TODAY.minusYears(25));
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (203,100,31,80.0,'PENDING')");

        UserBlockStatusResponse blocked = service.blockUser(DONOR_USER_ID, ADMIN_USER_ID, "192.0.2.1");
        assertFalse(blocked.active());
        assertEquals(2, blocked.withdrawnMatches());

        assertEquals("WITHDRAWN", jdbc.queryForObject("SELECT status FROM request_matches WHERE id=200", String.class));
        assertEquals("WITHDRAWN", jdbc.queryForObject("SELECT status FROM request_matches WHERE id=201", String.class));
        assertEquals("COMPLETED", jdbc.queryForObject("SELECT status FROM request_matches WHERE id=202", String.class));
        assertEquals(1, jdbc.queryForObject(
                "SELECT units_available FROM blood_inventory WHERE hospital_id=? AND blood_group='A+'",
                Integer.class, HOSP_ID));

        // Second donor can now accept Request 100 because the blocked donor's reservation was released
        var acceptResult = matchResponseService.accept(100L, 30L, "192.0.2.5");
        assertEquals("ACCEPTED", acceptResult.status());

        // Contact reveal is denied for the blocked donor (both on withdrawn 200 and completed 202)
        assertThrows(BusinessRuleException.class,
                () -> contactRevealService.revealDonorContact(100L, 200L, HOSP_USER_ID, "192.0.2.6"));
        assertThrows(BusinessRuleException.class,
                () -> contactRevealService.revealDonorContact(102L, 202L, HOSP_USER_ID, "192.0.2.6"));

        // Unblocking restores active flag without reviving withdrawn offers
        UserBlockStatusResponse unblocked = service.unblockUser(DONOR_USER_ID, ADMIN_USER_ID, "192.0.2.1");
        assertTrue(unblocked.active());
        assertEquals("WITHDRAWN", jdbc.queryForObject("SELECT status FROM request_matches WHERE id=200", String.class));
        assertEquals("WITHDRAWN", jdbc.queryForObject("SELECT status FROM request_matches WHERE id=201", String.class));
    }

    @Test
    void blockingAdminIsRejectedAndBlockingHospitalDoesNotLowerTrustScore() {
        assertThrows(BusinessRuleException.class,
                () -> service.blockUser(OTHER_ADMIN_USER_ID, ADMIN_USER_ID, "192.0.2.1"));

        jdbc.update("UPDATE hospitals SET verification_status='VERIFIED' WHERE id=?", HOSP_ID);
        OffsetDateTime future = OffsetDateTime.ofInstant(NOW.plusSeconds(7200), KARACHI);
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,units_fulfilled,urgency,status,expires_at)
                VALUES (100,?,'A+',2,0,'CRITICAL','OPEN',?)
                """, HOSP_ID, future);
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (200,100,?,90.0,'ACCEPTED')",
                DONOR_ID);

        UserBlockStatusResponse blocked = service.blockUser(HOSP_USER_ID, ADMIN_USER_ID, "192.0.2.1");
        assertEquals(1, blocked.cancelledRequests());
        assertEquals(1, blocked.withdrawnMatches());
        assertEquals("CANCELLED", jdbc.queryForObject("SELECT status FROM blood_requests WHERE id=100", String.class));
        assertEquals(100, jdbc.queryForObject("SELECT trust_score FROM hospitals WHERE id=?", Integer.class, HOSP_ID));
    }

    @Test
    void citiesCrudProtectsCitiesInUseAndDynamicCooldownChangesEligibilityWithoutRestart() {
        long lahoreId = jdbc.queryForObject("SELECT id FROM cities WHERE name='Lahore'", Long.class);
        assertThrows(BusinessRuleException.class, () -> service.deleteCity(lahoreId, ADMIN_USER_ID, "192.0.2.1"));

        CityResponse created = service.createCity(new CityMutationRequest("Sialkot", "Punjab"), ADMIN_USER_ID, "192.0.2.1");
        assertEquals("Sialkot", created.name());
        CityResponse updated = service.updateCity(created.id(), new CityMutationRequest("Gujrat", "Punjab"), ADMIN_USER_ID, "192.0.2.1");
        assertEquals("Gujrat", updated.name());
        service.deleteCity(created.id(), ADMIN_USER_ID, "192.0.2.1");
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM cities WHERE id=?", Long.class, created.id()));

        // Donor last donated 60 days ago: ineligible under default 90-day cooldown, eligible after lowering to 45
        Donor donor = donorRepository.findAllWithUserAndCityByIdIn(List.of(DONOR_ID)).get(0);
        assertEquals(90, service.getSettings().cooldownDays());
        assertFalse(eligibilityService.isEligible(donor, TODAY));

        service.updateSettings(45, ADMIN_USER_ID, "192.0.2.1");
        assertEquals(45, service.getSettings().cooldownDays());
        assertTrue(eligibilityService.isEligible(donor, TODAY));
    }

    @Test
    void auditFailureRollsBackHospitalVerificationAndSettingsChanges() {
        failAdminOpsAudit.set(true);
        assertThrows(IllegalStateException.class,
                () -> service.verifyHospital(HOSP_ID, ADMIN_USER_ID, "192.0.2.1"));
        assertEquals("PENDING", jdbc.queryForObject(
                "SELECT verification_status FROM hospitals WHERE id=?", String.class, HOSP_ID));
        assertThrows(IllegalStateException.class,
                () -> service.updateSettings(30, ADMIN_USER_ID, "192.0.2.1"));
        assertEquals(90, service.getSettings().cooldownDays());
    }
}
