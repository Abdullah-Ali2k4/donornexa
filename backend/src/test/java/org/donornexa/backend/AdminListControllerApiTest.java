package org.donornexa.backend;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:admin-lists-api;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "spring.jpa.show-sql=false"
})
class AdminListControllerApiTest {
    private static final String PASSWORD = "StrongPass123";
    private final JsonMapper mapper = JsonMapper.builder().build();

    @LocalServerPort private int port;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PasswordEncoder encoder;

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

        String hash = encoder.encode(PASSWORD);
        jdbc.update("INSERT INTO users(id,name,email,password_hash,user_role,active) VALUES (1,'Admin','admin@test',?,'ADMIN',TRUE)", hash);
        jdbc.update("INSERT INTO users(id,name,email,password_hash,user_role,active) VALUES (2,'=cmd','donor@test',?,'DONOR',TRUE)", hash);
        jdbc.update("""
                INSERT INTO donors(id,user_id,blood_group,city_id,weight_kg,date_of_birth,available,cnic,phone)
                SELECT 21, 2, 'O-', id, 70, ?, TRUE, '3520211111111', '03001112223' FROM cities WHERE name='Lahore'
                """, LocalDate.of(1996, 1, 1));
        jdbc.update("INSERT INTO users(id,name,email,password_hash,user_role,active) VALUES (3,'Hosp','hosp@test',?,'HOSPITAL',TRUE)", hash);
        jdbc.update("""
                INSERT INTO hospitals(id,user_id,city_id,name,phone,verification_status)
                SELECT 31, 3, id, 'Lahore Hospital', '03005556667', 'VERIFIED' FROM cities WHERE name='Lahore'
                """);
        OffsetDateTime t0 = OffsetDateTime.of(2026, 6, 15, 12, 0, 0, 0, ZoneOffset.of("+05:00"));
        jdbc.update("""
                INSERT INTO audit_logs(id,actor_user_id,entity,entity_id,action,old_value,new_value,occurred_at)
                VALUES (1,NULL,'BLOOD_REQUEST',99,'AUTO_EXPIRE','OPEN','EXPIRED',?)
                """, t0);
    }

    @Test
    void allListAndExportEndpointsEnforceAdminRoleRejectBadSortAndServeSafeCsv() throws Exception {
        var donor = new SessionClient(port);
        donor.login("donor@test", PASSWORD);
        var hospital = new SessionClient(port);
        hospital.login("hosp@test", PASSWORD);

        for (String path : List.of(
                "/api/admin/users", "/api/admin/users/export",
                "/api/admin/donors", "/api/admin/donors/export",
                "/api/admin/hospitals", "/api/admin/hospitals/export",
                "/api/admin/requests", "/api/admin/requests/export",
                "/api/admin/donations", "/api/admin/donations/export",
                "/api/admin/audit-logs", "/api/admin/audit-logs/export")) {
            assertEquals(403, donor.call("GET", path, null).statusCode(), path);
            assertEquals(403, hospital.call("GET", path, null).statusCode(), path);
        }

        var admin = new SessionClient(port);
        admin.login("admin@test", PASSWORD);

        assertEquals(400, admin.call("GET", "/api/admin/donors?sort=bad_column", null).statusCode());

        var donorsRes = admin.call("GET", "/api/admin/donors?page=0&size=1", null);
        assertEquals(200, donorsRes.statusCode(), donorsRes.body());
        JsonNode donorsJson = mapper.readTree(donorsRes.body());
        assertEquals(1L, donorsJson.get("totalElements").asLong());
        assertEquals(1, donorsJson.get("items").size());

        var exportRes = admin.call("GET", "/api/admin/donors/export", null);
        assertEquals(200, exportRes.statusCode(), exportRes.body());
        assertTrue(exportRes.headers().firstValue("Content-Type").orElseThrow().startsWith("text/csv"));
        assertTrue(exportRes.headers().firstValue("Content-Disposition").orElseThrow().contains("attachment"));
        assertTrue(exportRes.body().contains("'=cmd"));
        assertFalse(exportRes.body().contains("3520211111111"));
        assertFalse(exportRes.body().contains("03001112223"));

        var auditRes = admin.call("GET", "/api/admin/audit-logs", null);
        assertEquals(200, auditRes.statusCode(), auditRes.body());
        JsonNode auditJson = mapper.readTree(auditRes.body());
        assertEquals(1L, auditJson.get("totalElements").asLong());
        assertEquals("SYSTEM", auditJson.get("items").get(0).get("actorDisplay").asString());
        assertEquals("OPEN", auditJson.get("items").get(0).get("oldValue").asString());
        assertEquals("EXPIRED", auditJson.get("items").get(0).get("newValue").asString());
    }
}
