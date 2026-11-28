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

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:admin-ops-api;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "spring.jpa.show-sql=false"
})
class AdminOperationsControllerApiTest {
    private static final String PASSWORD = "StrongPass123";
    private static final ZoneId KARACHI = ZoneId.of("Asia/Karachi");
    private final JsonMapper mapper = JsonMapper.builder().build();

    @LocalServerPort private int port;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PasswordEncoder encoder;

    @BeforeEach
    void resetFixtures() {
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

        String hash = encoder.encode(PASSWORD);
        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,active) VALUES (1,'admin@test',?,'ADMIN',TRUE)", hash);
        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,active) VALUES (2,'admin2@test',?,'ADMIN',TRUE)", hash);
        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,active) VALUES (10,'hosp@test',?,'HOSPITAL',TRUE)", hash);
        jdbc.update("""
                INSERT INTO hospitals(id,user_id,city_id,name,phone,verification_status)
                SELECT 11, 10, id, 'Pending Medical', '03001112222', 'PENDING' FROM cities WHERE name='Lahore'
                """);
        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,active) VALUES (20,'donor@test',?,'DONOR',TRUE)", hash);
        jdbc.update("""
                INSERT INTO donors(id,user_id,blood_group,city_id,weight_kg,date_of_birth,available)
                SELECT 21, 20, 'A+', id, 70, ?, TRUE FROM cities WHERE name='Lahore'
                """, LocalDate.of(1996, 1, 1));
    }

    @Test
    void adminOperationsEnforceRbacKillLiveSessionsOnBlockVerifyHospitalsAndUpdateSettings() throws Exception {
        var donor = new SessionClient(port);
        donor.login("donor@test", PASSWORD);
        assertEquals(403, donor.call("POST", "/api/admin/hospitals/11/verify", "{}").statusCode());
        assertEquals(403, donor.call("PUT", "/api/admin/settings", "{\"cooldownDays\":60}").statusCode());

        var hospital = new SessionClient(port);
        hospital.login("hosp@test", PASSWORD);
        assertEquals(403, hospital.call("POST", "/api/admin/users/20/block", "{}").statusCode());
        String future = OffsetDateTime.ofInstant(Instant.now().plusSeconds(3600), KARACHI).toString();
        String createPayload = """
                {"bloodGroup":"A+","unitsNeeded":1,"urgency":"NORMAL","requiredBy":"%s"}
                """.formatted(future);
        // Pending hospital cannot create a request yet
        assertEquals(403, hospital.call("POST", "/api/requests", createPayload).statusCode());

        var admin = new SessionClient(port);
        admin.login("admin@test", PASSWORD);

        // Verify hospital -> can now create a request
        var verifyRes = admin.call("POST", "/api/admin/hospitals/11/verify", "{}");
        assertEquals(200, verifyRes.statusCode(), verifyRes.body());
        assertEquals("VERIFIED", mapper.readTree(verifyRes.body()).get("verificationStatus").asString());
        assertEquals(201, hospital.call("POST", "/api/requests", createPayload).statusCode());

        // Block donor who is currently logged in in second SessionClient -> immediate session invalidation + login refused
        var blockRes = admin.call("POST", "/api/admin/users/20/block", "{}");
        assertEquals(200, blockRes.statusCode(), blockRes.body());
        assertFalse(mapper.readTree(blockRes.body()).get("active").asBoolean());
        assertEquals(401, donor.call("GET", "/api/me", null).statusCode());
        assertEquals(401, donor.loginAttempt("donor@test", PASSWORD).statusCode());

        // Cannot block another admin
        assertEquals(409, admin.call("POST", "/api/admin/users/2/block", "{}").statusCode());

        // Unblock donor -> can log in again
        var unblockRes = admin.call("POST", "/api/admin/users/20/unblock", "{}");
        assertEquals(200, unblockRes.statusCode(), unblockRes.body());
        assertTrue(mapper.readTree(unblockRes.body()).get("active").asBoolean());
        donor.login("donor@test", PASSWORD);
        assertEquals(200, donor.call("GET", "/api/me", null).statusCode());

        // Deleting city in use returns 409; creating and deleting unused city works
        long lahoreId = jdbc.queryForObject("SELECT id FROM cities WHERE name='Lahore'", Long.class);
        assertEquals(409, admin.call("DELETE", "/api/admin/cities/" + lahoreId, null).statusCode());

        var cityRes = admin.call("POST", "/api/admin/cities", "{\"name\":\"Bahawalpur\",\"province\":\"Punjab\"}");
        assertEquals(201, cityRes.statusCode(), cityRes.body());
        long newCityId = mapper.readTree(cityRes.body()).get("id").asLong();
        assertEquals(204, admin.call("DELETE", "/api/admin/cities/" + newCityId, null).statusCode());

        // Settings validation (0 and negative rejected with 400) and valid update
        assertEquals(400, admin.call("PUT", "/api/admin/settings", "{\"cooldownDays\":0}").statusCode());
        assertEquals(400, admin.call("PUT", "/api/admin/settings", "{\"cooldownDays\":-5}").statusCode());
        var settingsRes = admin.call("PUT", "/api/admin/settings", "{\"cooldownDays\":60}");
        assertEquals(200, settingsRes.statusCode(), settingsRes.body());
        JsonNode settingsJson = mapper.readTree(settingsRes.body());
        assertEquals(60, settingsJson.get("cooldownDays").asInt());
    }
}
