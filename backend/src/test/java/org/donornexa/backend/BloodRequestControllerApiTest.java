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
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:blood-request-api;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "spring.jpa.show-sql=false"
})
class BloodRequestControllerApiTest {
    private static final String PASSWORD = "StrongPass123";
    private static final ZoneId KARACHI = ZoneId.of("Asia/Karachi");
    private static final long HOSPITAL_1_USER_ID = 50;
    private static final long HOSPITAL_1_ID = 51;
    private static final long HOSPITAL_2_USER_ID = 52;
    private static final long HOSPITAL_2_ID = 53;
    private static final long PENDING_HOSP_USER_ID = 54;
    private static final long PENDING_HOSP_ID = 55;
    private static final long DONOR_USER_ID = 1001;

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
    }

    @Test
    void verifiedHospitalCreatesRequestWithSessionIdentityAndEnforcesAuthAndValidation() throws Exception {
        String future = OffsetDateTime.ofInstant(Instant.now().plusSeconds(3600), KARACHI).toString();
        String past = OffsetDateTime.ofInstant(Instant.now().minusSeconds(60), KARACHI).toString();

        var anon = new SessionClient(port);
        assertEquals(401, anon.call("POST", "/api/requests", payload("A+", "NORMAL", future, HOSPITAL_2_ID)).statusCode());

        var donor = new SessionClient(port);
        donor.login("donor@example.test", PASSWORD);
        assertEquals(403, donor.call("POST", "/api/requests", payload("A+", "NORMAL", future, HOSPITAL_1_ID)).statusCode());

        var pending = new SessionClient(port);
        pending.login("pending@example.test", PASSWORD);
        assertEquals(403, pending.call("POST", "/api/requests", payload("A+", "NORMAL", future, HOSPITAL_1_ID)).statusCode());
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM blood_requests", Long.class));

        var hosp1 = new SessionClient(port);
        hosp1.login("hosp1@example.test", PASSWORD);

        assertEquals(400, hosp1.call("POST", "/api/requests", payload("Z+", "NORMAL", future, HOSPITAL_1_ID)).statusCode());
        assertEquals(400, hosp1.call("POST", "/api/requests", payload("A+", "NORMAL", past, HOSPITAL_1_ID)).statusCode());
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM blood_requests", Long.class));

        // Attempt to spoof hospitalId = HOSPITAL_2_ID in body; session's HOSPITAL_1_ID must win.
        var created = hosp1.call("POST", "/api/requests", payload("O-", "CRITICAL", future, HOSPITAL_2_ID));
        assertEquals(201, created.statusCode(), created.body());
        JsonNode body = mapper.readTree(created.body());
        long id = body.get("id").asLong();
        assertEquals("/api/requests/" + id, created.headers().firstValue("Location").orElseThrow());
        assertEquals(HOSPITAL_1_ID, body.get("hospitalId").asLong());
        assertEquals("OPEN", body.get("status").asString());
        assertEquals(1L, jdbc.queryForObject(
                "SELECT COUNT(*) FROM audit_logs WHERE entity='BLOOD_REQUEST' AND entity_id=? AND action='CREATE'",
                Long.class, id));

        assertEquals(200, hosp1.call("GET", "/api/requests/" + id, null).statusCode());
        var hosp2 = new SessionClient(port);
        hosp2.login("hosp2@example.test", PASSWORD);
        assertEquals(404, hosp2.call("GET", "/api/requests/" + id, null).statusCode());

        // 4th CRITICAL returns 409.
        assertEquals(201, hosp1.call("POST", "/api/requests", payload("A+", "CRITICAL", future, HOSPITAL_1_ID)).statusCode());
        assertEquals(201, hosp1.call("POST", "/api/requests", payload("B+", "CRITICAL", future, HOSPITAL_1_ID)).statusCode());
        var fourth = hosp1.call("POST", "/api/requests", payload("AB+", "CRITICAL", future, HOSPITAL_1_ID));
        assertEquals(409, fourth.statusCode(), fourth.body());
        assertTrue(fourth.body().contains("3"));
    }

    private String payload(String group, String urgency, String requiredBy, long spoofedHospitalId) {
        return """
                {"hospitalId":%d,"bloodGroup":"%s","unitsNeeded":2,"urgency":"%s",
                 "requiredBy":"%s","ward":"Emergency","notes":"Urgent need"}
                """.formatted(spoofedHospitalId, group, urgency, requiredBy);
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
