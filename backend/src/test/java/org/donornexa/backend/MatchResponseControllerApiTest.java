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
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:match-response-api;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "spring.jpa.show-sql=false"
})
class MatchResponseControllerApiTest {
    private static final String PASSWORD = "StrongPass123";
    private static final long HOSPITAL_USER_ID = 50;
    private static final long HOSPITAL_ID = 51;
    private static final long DONOR_1_USER_ID = 1001;
    private static final long DONOR_1_ID = 201;
    private static final long DONOR_2_USER_ID = 1002;
    private static final long DONOR_2_ID = 202;
    private static final long DONOR_3_USER_ID = 1003;
    private static final long DONOR_3_ID = 203;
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
        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,active) VALUES (?,?,?,?,TRUE)",
                HOSPITAL_USER_ID, "hospital@example.test", hash, "HOSPITAL");
        jdbc.update("""
                INSERT INTO hospitals(id,user_id,city_id,name,phone,verification_status)
                SELECT ?, ?, id, 'Test Hospital', '03000000000', 'VERIFIED' FROM cities WHERE name='Lahore'
                """, HOSPITAL_ID, HOSPITAL_USER_ID);
        addDonor(DONOR_1_ID, DONOR_1_USER_ID, "donor1@example.test", hash);
        addDonor(DONOR_2_ID, DONOR_2_USER_ID, "donor2@example.test", hash);
        addDonor(DONOR_3_ID, DONOR_3_USER_ID, "donor3@example.test", hash);

        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,urgency,status,expires_at)
                VALUES (?, ?, 'A+', 1, 'NORMAL', 'OPEN', ?)
                """, REQUEST_ID, HOSPITAL_ID, OffsetDateTime.ofInstant(Instant.now().plusSeconds(3600), ZoneOffset.UTC));
    }

    @Test
    void enforcesAuthRoleAndCsrfOnAcceptAndPersistsAuditContext() throws Exception {
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (401,?, ?,80,'PENDING')",
                REQUEST_ID, DONOR_1_ID);

        var anon = new SessionClient(port);
        assertEquals(401, anon.call("POST", "/api/requests/" + REQUEST_ID + "/accept", null).statusCode());

        var hospital = new SessionClient(port);
        hospital.login("hospital@example.test", PASSWORD);
        assertEquals(403, hospital.call("POST", "/api/requests/" + REQUEST_ID + "/accept", null).statusCode());

        var donor = new SessionClient(port);
        donor.login("donor1@example.test", PASSWORD);
        assertEquals(403, donor.raw("POST", "/api/requests/" + REQUEST_ID + "/accept", null,
                "application/json", null).statusCode());
        assertEquals("PENDING", jdbc.queryForObject(
                "SELECT status FROM request_matches WHERE id=401", String.class));

        var ok = donor.call("POST", "/api/requests/" + REQUEST_ID + "/accept", null);
        assertEquals(200, ok.statusCode(), ok.body());
        JsonNode body = mapper.readTree(ok.body());
        assertEquals("ACCEPTED", body.get("status").asString());
        assertEquals(1, body.get("reservedUnits").asInt());
        assertEquals(0, body.get("remainingCapacity").asInt());

        Map<String, Object> audit = jdbc.queryForMap(
                "SELECT action, actor_user_id, ip_address FROM audit_logs WHERE entity_id=401");
        assertEquals("ACCEPT", audit.get("ACTION"));
        assertEquals(DONOR_1_USER_ID, audit.get("ACTOR_USER_ID"));
        assertFalse(String.valueOf(audit.get("IP_ADDRESS")).isBlank());
    }

    @Test
    void acceptReturns409ForOtherDonorAndWhenCapacityIsExhausted() throws Exception {
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (401,?,?,80,'PENDING')",
                REQUEST_ID, DONOR_1_ID);
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (403,?,?,75,'PENDING')",
                REQUEST_ID, DONOR_3_ID);

        var uninvited = new SessionClient(port);
        uninvited.login("donor2@example.test", PASSWORD);
        assertEquals(409, uninvited.call("POST", "/api/requests/" + REQUEST_ID + "/accept", null).statusCode());

        var winner = new SessionClient(port);
        winner.login("donor1@example.test", PASSWORD);
        assertEquals(200, winner.call("POST", "/api/requests/" + REQUEST_ID + "/accept", null).statusCode());

        var lateDonor = new SessionClient(port);
        lateDonor.login("donor3@example.test", PASSWORD);
        assertEquals(409, lateDonor.call("POST", "/api/requests/" + REQUEST_ID + "/accept", null).statusCode());
    }

    @Test
    void declineSupportsEmptyAndJsonBodyAndRejectsOverlongReason() throws Exception {
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (401,?,?,80,'PENDING')",
                REQUEST_ID, DONOR_1_ID);
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (402,?,?,75,'PENDING')",
                REQUEST_ID, DONOR_2_ID);
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (403,?,?,70,'PENDING')",
                REQUEST_ID, DONOR_3_ID);

        var donor1 = new SessionClient(port);
        donor1.login("donor1@example.test", PASSWORD);
        var noBody = donor1.call("POST", "/api/requests/" + REQUEST_ID + "/decline", null);
        assertEquals(200, noBody.statusCode(), noBody.body());
        JsonNode noBodyJson = mapper.readTree(noBody.body());
        assertEquals("DECLINED", noBodyJson.get("status").asString());
        assertTrue(noBodyJson.get("declineReason").isNull());

        var donor2 = new SessionClient(port);
        donor2.login("donor2@example.test", PASSWORD);
        var withReason = donor2.call("POST", "/api/requests/" + REQUEST_ID + "/decline",
                "{\"reason\":\"  Out of city  \"}");
        assertEquals(200, withReason.statusCode(), withReason.body());
        assertEquals("Out of city", mapper.readTree(withReason.body()).get("declineReason").asString());

        var donor3 = new SessionClient(port);
        donor3.login("donor3@example.test", PASSWORD);
        var tooLong = donor3.call("POST", "/api/requests/" + REQUEST_ID + "/decline",
                "{\"reason\":\"" + "x".repeat(501) + "\"}");
        assertEquals(400, tooLong.statusCode(), tooLong.body());
    }

    private void addDonor(long donorId, long userId, String email, String hash) {
        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,active) VALUES (?,?,?,?,TRUE)",
                userId, email, hash, "DONOR");
        jdbc.update("""
                INSERT INTO donors(id,user_id,blood_group,city_id,weight_kg,date_of_birth,available)
                SELECT ?, ?, 'A+', id, 70, DATE '2000-01-01', TRUE FROM cities WHERE name='Lahore'
                """, donorId, userId);
    }
}
