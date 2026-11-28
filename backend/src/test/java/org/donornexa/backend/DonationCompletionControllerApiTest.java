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
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:donation-completion-api;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "spring.jpa.show-sql=false"
})
class DonationCompletionControllerApiTest {
    private static final String PASSWORD = "StrongPass123";
    private static final long HOSPITAL_1_USER_ID = 50;
    private static final long HOSPITAL_1_ID = 51;
    private static final long HOSPITAL_2_USER_ID = 52;
    private static final long HOSPITAL_2_ID = 53;
    private static final long PENDING_HOSP_USER_ID = 54;
    private static final long PENDING_HOSP_ID = 55;
    private static final long DONOR_USER_ID = 1001;
    private static final long DONOR_ID = 201;
    private static final long REQUEST_ID = 301;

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
        addHospital(HOSPITAL_1_ID, HOSPITAL_1_USER_ID, "hosp1@example.test", "Verified One", "VERIFIED", hash);
        addHospital(HOSPITAL_2_ID, HOSPITAL_2_USER_ID, "hosp2@example.test", "Verified Two", "VERIFIED", hash);
        addHospital(PENDING_HOSP_ID, PENDING_HOSP_USER_ID, "pending@example.test", "Pending Hosp", "PENDING", hash);

        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,active) VALUES (?,?,?,?,TRUE)",
                DONOR_USER_ID, "donor@example.test", hash, "DONOR");
        jdbc.update("""
                INSERT INTO donors(id,user_id,blood_group,city_id,weight_kg,date_of_birth,available)
                SELECT ?, ?, 'A+', id, 70, DATE '2000-01-01', TRUE FROM cities WHERE name='Lahore'
                """, DONOR_ID, DONOR_USER_ID);
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,urgency,status,expires_at)
                VALUES (?, ?, 'A+', 1, 'NORMAL', 'OPEN', ?)
                """, REQUEST_ID, HOSPITAL_1_ID,
                OffsetDateTime.ofInstant(Instant.now().plusSeconds(3600), ZoneOffset.UTC));
    }

    @Test
    void enforcesRoleOwnershipAndCompletesAcceptedMatchOnce() throws Exception {
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (401,?,?,80,'PENDING')",
                REQUEST_ID, DONOR_ID);

        String path = "/api/requests/" + REQUEST_ID + "/matches/401/complete";
        var anon = new SessionClient(port);
        assertEquals(401, anon.call("POST", path, null).statusCode());

        var donor = new SessionClient(port);
        donor.login("donor@example.test", PASSWORD);
        assertEquals(403, donor.call("POST", path, null).statusCode());

        var pending = new SessionClient(port);
        pending.login("pending@example.test", PASSWORD);
        assertEquals(403, pending.call("POST", path, null).statusCode());

        var otherHosp = new SessionClient(port);
        otherHosp.login("hosp2@example.test", PASSWORD);
        assertEquals(403, otherHosp.call("POST", path, null).statusCode());

        var ownerHosp = new SessionClient(port);
        ownerHosp.login("hosp1@example.test", PASSWORD);
        assertEquals(409, ownerHosp.call("POST", path, null).statusCode());

        jdbc.update("UPDATE request_matches SET status='ACCEPTED' WHERE id=401");
        var ok = ownerHosp.call("POST", path, null);
        assertEquals(200, ok.statusCode(), ok.body());
        JsonNode body = mapper.readTree(ok.body());
        assertEquals(1, body.get("units").asInt());
        assertEquals("FULFILLED", body.get("requestStatus").asString());
        assertEquals(1, body.get("hospitalInventoryUnits").asInt());

        assertEquals(409, ownerHosp.call("POST", path, null).statusCode());
        assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM donations", Long.class));
    }

    private void addHospital(long hospitalId, long userId, String email, String name, String status, String hash) {
        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,active) VALUES (?,?,?,?,TRUE)",
                userId, email, hash, "HOSPITAL");
        jdbc.update("""
                INSERT INTO hospitals(id,user_id,city_id,name,phone,verification_status)
                SELECT ?, ?, id, ?, '03001112222', ? FROM cities WHERE name='Lahore'
                """, hospitalId, userId, name, status);
    }
}
