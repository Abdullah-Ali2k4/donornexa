package org.donornexa.backend;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.sql.DataSource;
import java.sql.Connection;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:default-seed-migration;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "spring.jpa.show-sql=false"
})
class DefaultSeedMigrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcTemplate jdbc;

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void seedsAdminDonorAndVerifiedHospitalWithWorkingLoginsAndMatching() throws Exception {
        assertEquals(1L, jdbc.queryForObject(
                "SELECT COUNT(*) FROM users WHERE email = 'admin@donornexa.pk' AND user_role = 'ADMIN'", Long.class));
        assertEquals(1L, jdbc.queryForObject(
                "SELECT COUNT(*) FROM users WHERE email = 'donor@donornexa.pk' AND user_role = 'DONOR'", Long.class));
        assertEquals(1L, jdbc.queryForObject(
                "SELECT COUNT(*) FROM users WHERE email = 'hospital@donornexa.pk' AND user_role = 'HOSPITAL'", Long.class));

        // Re-running V12 SQL must stay idempotent with zero duplicates.
        try (Connection conn = dataSource.getConnection()) {
            ScriptUtils.executeSqlScript(conn, new ClassPathResource("db/migration/V12__default_accounts.sql"));
        }
        assertEquals(3L, jdbc.queryForObject("SELECT COUNT(*) FROM users", Long.class));
        assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM donors", Long.class));
        assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM hospitals", Long.class));

        // Admin login + endpoint check
        SessionClient admin = new SessionClient(port);
        admin.login("admin@donornexa.pk", "DemoPass123!");
        var adminStats = admin.call("GET", "/api/admin/stats/requests-per-week", null);
        assertEquals(200, adminStats.statusCode(), adminStats.body());

        // Donor login + eligibility profile check
        SessionClient donor = new SessionClient(port);
        donor.login("donor@donornexa.pk", "DemoPass123!");
        var donorMe = donor.call("GET", "/api/donors/me", null);
        assertEquals(200, donorMe.statusCode(), donorMe.body());
        JsonNode donorJson = mapper.readTree(donorMe.body());
        assertEquals("O-", donorJson.get("bloodGroup").asString());
        assertTrue(donorJson.get("available").asBoolean());
        assertTrue(donorJson.get("cooldownEligible").asBoolean());

        // Hospital login + VERIFIED check + request creation that matches default donor
        SessionClient hospital = new SessionClient(port);
        hospital.login("hospital@donornexa.pk", "DemoPass123!");
        var hospitalMe = hospital.call("GET", "/api/hospitals/me", null);
        assertEquals(200, hospitalMe.statusCode(), hospitalMe.body());
        JsonNode hospitalJson = mapper.readTree(hospitalMe.body());
        assertEquals("VERIFIED", hospitalJson.get("verificationStatus").asString());

        String requiredBy = OffsetDateTime.now(ZoneOffset.ofHours(5)).plusHours(6).toString();
        String createBody = """
                {"bloodGroup":"O+","unitsNeeded":1,"urgency":"URGENT","requiredBy":"%s","ward":"ER","notes":"Seed verification"}
                """.formatted(requiredBy);
        var created = hospital.call("POST", "/api/requests", createBody);
        assertEquals(201, created.statusCode(), created.body());

        var matchesRes = donor.call("GET", "/api/donors/me/matches", null);
        assertEquals(200, matchesRes.statusCode(), matchesRes.body());
        JsonNode matches = mapper.readTree(matchesRes.body());
        assertEquals(1, matches.size());
        assertEquals("PENDING", matches.get(0).get("matchStatus").asString());
    }
}
