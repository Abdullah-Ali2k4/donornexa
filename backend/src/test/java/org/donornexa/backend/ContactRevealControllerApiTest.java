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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:contact-reveal-api;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "spring.jpa.show-sql=false"
})
class ContactRevealControllerApiTest {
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

        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,name,active) VALUES (?,?,?,?,?,TRUE)",
                DONOR_USER_ID, "secret.donor@example.test", hash, "DONOR", "Secret Donor Name");
        jdbc.update("""
                INSERT INTO donors(id,user_id,blood_group,city_id,weight_kg,date_of_birth,available,phone,cnic)
                SELECT ?, ?, 'A+', id, 70, DATE '2000-01-01', TRUE, '03009876543', '3520212345671'
                FROM cities WHERE name='Lahore'
                """, DONOR_ID, DONOR_USER_ID);
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,urgency,status,expires_at)
                VALUES (?, ?, 'A+', 2, 'NORMAL', 'OPEN', ?)
                """, REQUEST_ID, HOSPITAL_1_ID,
                OffsetDateTime.ofInstant(Instant.now().plusSeconds(3600), ZoneOffset.UTC));
    }

    @Test
    void preAcceptMatchListHidesPhoneAndEmailInRawJsonAndRejectsPreAcceptReveal() throws Exception {
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (401,?,?,85,'PENDING')",
                REQUEST_ID, DONOR_ID);

        var hosp1 = new SessionClient(port);
        hosp1.login("hosp1@example.test", PASSWORD);

        var listRes = hosp1.call("GET", "/api/requests/" + REQUEST_ID + "/matches", null);
        assertEquals(200, listRes.statusCode(), listRes.body());
        JsonNode array = mapper.readTree(listRes.body());
        assertEquals(1, array.size());
        JsonNode item = array.get(0);
        assertFalse(item.has("phone"));
        assertFalse(item.has("email"));
        assertFalse(item.has("name"));
        assertFalse(item.has("cnic"));
        assertEquals("03**-*******", item.get("maskedPhone").asString());
        assertFalse(listRes.body().contains("03009876543"));
        assertFalse(listRes.body().contains("0300-9876543"));
        assertFalse(listRes.body().contains("secret.donor@example.test"));
        assertFalse(listRes.body().contains("Secret Donor Name"));

        var preAcceptReveal = hosp1.call("POST", "/api/requests/" + REQUEST_ID + "/matches/401/reveal", null);
        assertEquals(409, preAcceptReveal.statusCode());
        assertFalse(preAcceptReveal.body().contains("03009876543"));
        assertFalse(preAcceptReveal.body().contains("secret.donor@example.test"));
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs", Long.class));
    }

    @Test
    void revealEnforcesOwnershipAndRolesAndAuditsAfterAccept() throws Exception {
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (401,?,?,85,'ACCEPTED')",
                REQUEST_ID, DONOR_ID);

        var anon = new SessionClient(port);
        assertEquals(401, anon.call("POST", "/api/requests/" + REQUEST_ID + "/matches/401/reveal", null).statusCode());

        var donor = new SessionClient(port);
        donor.login("secret.donor@example.test", PASSWORD);
        assertEquals(403, donor.call("POST", "/api/requests/" + REQUEST_ID + "/matches/401/reveal", null).statusCode());

        var pendingHosp = new SessionClient(port);
        pendingHosp.login("pending@example.test", PASSWORD);
        assertEquals(403, pendingHosp.call("POST", "/api/requests/" + REQUEST_ID + "/matches/401/reveal", null).statusCode());

        var otherHosp = new SessionClient(port);
        otherHosp.login("hosp2@example.test", PASSWORD);
        assertEquals(403, otherHosp.call("POST", "/api/requests/" + REQUEST_ID + "/matches/401/reveal", null).statusCode());
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs", Long.class));

        var ownerHosp = new SessionClient(port);
        ownerHosp.login("hosp1@example.test", PASSWORD);
        var ok = ownerHosp.call("POST", "/api/requests/" + REQUEST_ID + "/matches/401/reveal", null);
        assertEquals(200, ok.statusCode(), ok.body());
        assertTrue(ok.headers().firstValue("Cache-Control").orElseThrow().contains("no-store"));
        JsonNode revealed = mapper.readTree(ok.body());
        assertEquals("Secret Donor Name", revealed.get("name").asString());
        assertEquals("0300-9876543", revealed.get("phone").asString());
        assertEquals("secret.donor@example.test", revealed.get("email").asString());
        assertFalse(revealed.has("cnic"));
        assertEquals(1L, jdbc.queryForObject(
                "SELECT COUNT(*) FROM audit_logs WHERE action='REVEAL' AND entity_id=401", Long.class));
    }

    private void addHospital(long hospitalId, long userId, String email, String name, String status, String hash) {
        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,name,active) VALUES (?,?,?,?,?,TRUE)",
                userId, email, hash, "HOSPITAL", name);
        jdbc.update("""
                INSERT INTO hospitals(id,user_id,city_id,name,phone,verification_status)
                SELECT ?, ?, id, ?, '03001112222', ? FROM cities WHERE name='Lahore'
                """, hospitalId, userId, name, status);
    }
}
