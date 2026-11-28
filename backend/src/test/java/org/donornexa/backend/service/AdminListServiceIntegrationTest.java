package org.donornexa.backend.service;

import jakarta.validation.ConstraintViolationException;
import org.donornexa.backend.dto.AdminListDtos.AuditLogListItem;
import org.donornexa.backend.dto.AdminListDtos.DonorListItem;
import org.donornexa.backend.dto.PagedResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:admin-lists-service;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE"
})
class AdminListServiceIntegrationTest {

    @Autowired private AdminListService service;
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

        // Seed 6 donors sharing the same bloodGroup ('A+') to test SQL filtering + stable pagination across ties.
        for (int i = 1; i <= 6; i++) {
            long userId = 100L + i;
            long donorId = 200L + i;
            String name = i == 1 ? "=cmd_donor" : "Donor " + i;
            jdbc.update("INSERT INTO users(id,name,email,password_hash,user_role,active) VALUES (?,?,?,?,'DONOR',TRUE)",
                    userId, name, "donor" + i + "@example.test", "hash");
            jdbc.update("""
                    INSERT INTO donors(id,user_id,blood_group,city_id,weight_kg,date_of_birth,available,cnic,phone)
                    SELECT ?, ?, 'A+', id, 70, ?, TRUE, ?, ? FROM cities WHERE name='Lahore'
                    """, donorId, userId, LocalDate.of(1995, 1, 1),
                    "352021234567" + i, "0300123456" + i);
        }

        // One hospital + request + donation + audit rows (1 human, 1 SYSTEM)
        jdbc.update("INSERT INTO users(id,name,email,password_hash,user_role,active) VALUES (50,'Staff','hosp@example.test','hash','HOSPITAL',TRUE)");
        jdbc.update("""
                INSERT INTO hospitals(id,user_id,city_id,name,phone,verification_status)
                SELECT 51, 50, id, 'Lahore Central', '03009998888', 'VERIFIED' FROM cities WHERE name='Lahore'
                """);
        OffsetDateTime t0 = OffsetDateTime.of(2026, 6, 15, 12, 0, 0, 0, ZoneOffset.of("+05:00"));
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,units_fulfilled,urgency,status,expires_at,created_at)
                VALUES (300,51,'A+',2,1,'URGENT','OPEN',?,?)
                """, t0.plusHours(5), t0);
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (400,300,201,90.0,'COMPLETED')");
        jdbc.update("INSERT INTO donations(id,match_id,units,donated_on,verified_by) VALUES (500,400,1,?,50)",
                LocalDate.of(2026, 6, 15));

        jdbc.update("""
                INSERT INTO audit_logs(id,actor_user_id,entity,entity_id,action,old_value,new_value,occurred_at)
                VALUES (1,50,'BLOOD_REQUEST',300,'CREATE',NULL,'OPEN',?)
                """, t0);
        jdbc.update("""
                INSERT INTO audit_logs(id,actor_user_id,entity,entity_id,action,old_value,new_value,occurred_at)
                VALUES (2,NULL,'BLOOD_REQUEST',300,'AUTO_EXPIRE','OPEN','EXPIRED',?)
                """, t0.plusMinutes(5));
    }

    @Test
    void donorPaginationIsStableAcrossSharedSortValuesAndSqlPaged() {
        PagedResponse<DonorListItem> page0 = service.listDonors(null, "A+", null, true, "bloodGroup", "ASC", 0, 2);
        PagedResponse<DonorListItem> page1 = service.listDonors(null, "A+", null, true, "bloodGroup", "ASC", 1, 2);
        PagedResponse<DonorListItem> page2 = service.listDonors(null, "A+", null, true, "bloodGroup", "ASC", 2, 2);

        assertEquals(6L, page0.totalElements());
        assertEquals(3, page0.totalPages());
        assertEquals(2, page0.items().size());
        assertEquals(2, page1.items().size());
        assertEquals(2, page2.items().size());

        Set<Long> seenIds = new HashSet<>();
        page0.items().forEach(d -> seenIds.add(d.id()));
        page1.items().forEach(d -> seenIds.add(d.id()));
        page2.items().forEach(d -> seenIds.add(d.id()));
        assertEquals(6, seenIds.size());
    }

    @Test
    void invalidSortKeyOrPaginationIsRejectedWithConstraintViolation() {
        assertThrows(ConstraintViolationException.class,
                () -> service.listDonors(null, null, null, null, "id; DROP TABLE users", "ASC", 0, 20));
        assertThrows(ConstraintViolationException.class,
                () -> service.listUsers(null, null, null, null, null, "createdAt", "SIDEWAYS", 0, 20));
        assertThrows(ConstraintViolationException.class,
                () -> service.listUsers(null, null, null, null, null, "createdAt", "ASC", -1, 20));
        assertThrows(ConstraintViolationException.class,
                () -> service.listUsers(null, null, null, null, null, "createdAt", "ASC", 0, 101));
    }

    @Test
    void csvExportContainsAllFilteredRowsNeutralizesFormulasAndOmitsCnicAndPhone() {
        String csv = new String(
                service.exportDonorsCsv(null, "A+", null, true, "id", "ASC"),
                StandardCharsets.UTF_8);

        String[] lines = csv.split("\r\n");
        assertEquals(7, lines.length); // header + all 6 matching donors
        assertTrue(csv.contains("'=cmd_donor"));
        assertFalse(csv.contains("3520212345671"));
        assertFalse(csv.contains("03001234561"));
        assertFalse(lines[0].contains("cnic"));
        assertFalse(lines[0].contains("phone"));
    }

    @Test
    void partialCaseInsensitiveSearchAndAuditLogIncludeSystemAndOldNewValues() {
        PagedResponse<DonorListItem> search = service.listDonors("dOnOr 4", null, null, null, "id", "ASC", 0, 20);
        assertEquals(1L, search.totalElements());
        assertEquals("Donor 4", search.items().get(0).name());

        PagedResponse<AuditLogListItem> logs = service.listAuditLogs(
                null, null, null, null, null, null, null, "occurredAt", "DESC", 0, 20);
        assertEquals(2L, logs.totalElements());
        AuditLogListItem systemRow = logs.items().get(0);
        assertNull(systemRow.actorUserId());
        assertEquals("SYSTEM", systemRow.actorDisplay());
        assertEquals("OPEN", systemRow.oldValue());
        assertEquals("EXPIRED", systemRow.newValue());

        assertEquals(1L, service.listDonations(null, "A+", null, null, null, "donatedOn", "DESC", 0, 20).totalElements());
        assertEquals(1L, service.listHospitals("central", null, "VERIFIED", "name", "ASC", 0, 20).totalElements());
        assertEquals(1L, service.listRequests(null, "A+", "URGENT", "OPEN", null, null, null, "createdAt", "DESC", 0, 20).totalElements());
    }
}
