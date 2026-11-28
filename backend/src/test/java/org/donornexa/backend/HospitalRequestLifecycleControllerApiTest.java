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
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:request-lifecycle-api;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "spring.jpa.show-sql=false"
})
class HospitalRequestLifecycleControllerApiTest {
    private static final String PASSWORD = "StrongPass123";
    private static final ZoneId KARACHI = ZoneId.of("Asia/Karachi");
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
        addHospital(11L, 10L, "hosp1@test", "VERIFIED", hash);
        addHospital(21L, 20L, "hosp2@test", "VERIFIED", hash);
        addHospital(31L, 30L, "pending@test", "PENDING", hash);
        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,active) VALUES (40,'donor@test',?,'DONOR',TRUE)", hash);
        jdbc.update("""
                INSERT INTO donors(id,user_id,blood_group,city_id,weight_kg,date_of_birth,available)
                SELECT 41, 40, 'O-', id, 70, ?, TRUE FROM cities WHERE name='Lahore'
                """, LocalDate.of(1996, 1, 1));
    }

    @Test
    void closeAndCancelEnforceOwnershipAuthDeadlineAndTrustPenalty() throws Exception {
        OffsetDateTime future = OffsetDateTime.ofInstant(Instant.now().plusSeconds(3600), KARACHI);
        OffsetDateTime past = OffsetDateTime.ofInstant(Instant.now().minusSeconds(60), KARACHI);

        // Request 100: open, 0 completed, 1 accepted -> cancel lowers trust 100 -> 90
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,units_fulfilled,urgency,status,expires_at)
                VALUES (100,11,'A+',2,0,'URGENT','OPEN',?)
                """, future);
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (200,100,41,90.0,'ACCEPTED')");

        // Request 101: open, 1 completed -> close succeeds, trust stays 90
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,units_fulfilled,urgency,status,expires_at)
                VALUES (101,11,'O-',2,1,'CRITICAL','OPEN',?)
                """, future);
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score,status) VALUES (201,101,41,92.0,'COMPLETED')");
        jdbc.update("INSERT INTO donations(id,match_id,units,donated_on,verified_by) VALUES (301,201,1,?,10)",
                LocalDate.of(2026, 6, 15));

        // Request 102: past deadline
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,units_fulfilled,urgency,status,expires_at)
                VALUES (102,11,'B+',1,0,'NORMAL','OPEN',?)
                """, past);

        var anon = new SessionClient(port);
        assertEquals(401, anon.call("POST", "/api/requests/100/cancel", "{}").statusCode());

        var donor = new SessionClient(port);
        donor.login("donor@test", PASSWORD);
        assertEquals(403, donor.call("POST", "/api/requests/100/cancel", "{}").statusCode());

        var pending = new SessionClient(port);
        pending.login("pending@test", PASSWORD);
        assertEquals(403, pending.call("POST", "/api/requests/100/cancel", "{}").statusCode());

        var otherHospital = new SessionClient(port);
        otherHospital.login("hosp2@test", PASSWORD);
        assertEquals(404, otherHospital.call("POST", "/api/requests/100/cancel", "{}").statusCode());

        var owner = new SessionClient(port);
        owner.login("hosp1@test", PASSWORD);

        var cancelRes = owner.call("POST", "/api/requests/100/cancel", "{}");
        assertEquals(200, cancelRes.statusCode(), cancelRes.body());
        JsonNode cancelJson = mapper.readTree(cancelRes.body());
        assertEquals("CANCELLED", cancelJson.get("status").asString());
        assertEquals(90, cancelJson.get("trustScore").asInt());
        assertTrue(cancelJson.get("trustPenaltyApplied").asBoolean());

        // Retrying cancel on terminal request returns 409
        assertEquals(409, owner.call("POST", "/api/requests/100/cancel", "{}").statusCode());

        // Past-deadline request returns 409
        assertEquals(409, owner.call("POST", "/api/requests/102/cancel", "{}").statusCode());

        // Close partial request returns 200 and preserves trustScore 90
        var closeRes = owner.call("POST", "/api/requests/101/close", "{}");
        assertEquals(200, closeRes.statusCode(), closeRes.body());
        JsonNode closeJson = mapper.readTree(closeRes.body());
        assertEquals("CLOSED", closeJson.get("status").asString());
        assertEquals(90, closeJson.get("trustScore").asInt());
    }

    private void addHospital(long hospitalId, long userId, String email, String status, String hash) {
        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,active) VALUES (?,?,?,'HOSPITAL',TRUE)",
                userId, email, hash);
        jdbc.update("""
                INSERT INTO hospitals(id,user_id,city_id,name,phone,verification_status)
                SELECT ?, ?, id, 'Hospital', '03001112222', ? FROM cities WHERE name='Lahore'
                """, hospitalId, userId, status);
    }
}
