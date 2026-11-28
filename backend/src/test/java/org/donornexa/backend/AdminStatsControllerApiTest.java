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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:admin-stats-api;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "spring.jpa.show-sql=false"
})
class AdminStatsControllerApiTest {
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
        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,active) VALUES (1,'admin@test',?,'ADMIN',TRUE)", hash);
        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,active) VALUES (2,'donor@test',?,'DONOR',TRUE)", hash);
        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,active) VALUES (3,'hosp@test',?,'HOSPITAL',TRUE)", hash);
    }

    @Test
    void statsEndpointsRequireAdminAndHandleZeroDataAndBadRangesCleanly() throws Exception {
        var anon = new SessionClient(port);
        assertEquals(401, anon.call("GET", "/api/admin/stats/requests-per-week", null).statusCode());
        assertEquals(401, anon.call("GET", "/api/admin/stats/demand-vs-supply", null).statusCode());
        assertEquals(401, anon.call("GET", "/api/admin/stats/fulfilment-rate", null).statusCode());

        var donor = new SessionClient(port);
        donor.login("donor@test", PASSWORD);
        assertEquals(403, donor.call("GET", "/api/admin/stats/requests-per-week", null).statusCode());
        assertEquals(403, donor.call("GET", "/api/admin/stats/demand-vs-supply", null).statusCode());
        assertEquals(403, donor.call("GET", "/api/admin/stats/fulfilment-rate", null).statusCode());

        var hospital = new SessionClient(port);
        hospital.login("hosp@test", PASSWORD);
        assertEquals(403, hospital.call("GET", "/api/admin/stats/requests-per-week", null).statusCode());

        var admin = new SessionClient(port);
        admin.login("admin@test", PASSWORD);

        var weeksRes = admin.call("GET", "/api/admin/stats/requests-per-week?from=2026-06-01&to=2026-06-14", null);
        assertEquals(200, weeksRes.statusCode(), weeksRes.body());
        JsonNode weeksJson = mapper.readTree(weeksRes.body());
        assertEquals(0L, weeksJson.get("totalRequests").asLong());
        assertEquals(2, weeksJson.get("weeks").size());

        var dsRes = admin.call("GET", "/api/admin/stats/demand-vs-supply", null);
        assertEquals(200, dsRes.statusCode(), dsRes.body());
        JsonNode dsJson = mapper.readTree(dsRes.body());
        assertEquals(8, dsJson.size());

        var rateRes = admin.call("GET", "/api/admin/stats/fulfilment-rate?from=2026-06-01&to=2026-06-14", null);
        assertEquals(200, rateRes.statusCode(), rateRes.body());
        JsonNode rateJson = mapper.readTree(rateRes.body());
        assertFalse(rateJson.get("hasData").asBoolean());
        assertTrue(rateJson.get("fulfilmentPct").isNull());
        assertEquals("No data", rateJson.get("message").asString());

        var badRange = admin.call("GET", "/api/admin/stats/requests-per-week?from=2026-06-20&to=2026-06-01", null);
        assertEquals(400, badRange.statusCode(), badRange.body());
    }
}
