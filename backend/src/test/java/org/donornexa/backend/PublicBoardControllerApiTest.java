package org.donornexa.backend;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:public-board-api;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "spring.jpa.show-sql=false"
})
class PublicBoardControllerApiTest {
    private static final ZoneId KARACHI = ZoneId.of("Asia/Karachi");

    private final JsonMapper mapper = JsonMapper.builder().build();

    @LocalServerPort private int port;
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

        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,active) VALUES (10,'hosp@test','h','HOSPITAL',TRUE)");
        jdbc.update("""
                INSERT INTO hospitals(id,user_id,city_id,name,phone,verification_status)
                SELECT 11, 10, id, 'Karachi Trauma Center', '03009998888', 'VERIFIED' FROM cities WHERE name='Karachi'
                """);
        jdbc.update("INSERT INTO users(id,email,password_hash,user_role,active) VALUES (20,'donor@test','h','DONOR',TRUE)");
        jdbc.update("""
                INSERT INTO donors(id,user_id,blood_group,city_id,weight_kg,date_of_birth,available)
                SELECT 21, 20, 'O-', id, 70, ?, TRUE FROM cities WHERE name='Karachi'
                """, LocalDate.of(1997, 4, 10));
    }

    @Test
    void publicEndpointsReturnExactSchemaWithoutAuthAndNeverLeakNotesOrPatientDetails() throws Exception {
        OffsetDateTime future = OffsetDateTime.ofInstant(Instant.now().plusSeconds(3600), KARACHI);
        OffsetDateTime past = OffsetDateTime.ofInstant(Instant.now().minusSeconds(300), KARACHI);

        // Request containing sensitive patient name + phone in ward and notes
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,units_fulfilled,urgency,status,expires_at,ward,notes)
                VALUES (100,11,'AB-',2,0,'CRITICAL','OPEN',?,'Ward-9 SecretPatient','Patient Bilal Raza 0300-7654321')
                """, future);
        // Expired-but-unswept OPEN request (excluded)
        jdbc.update("""
                INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,units_fulfilled,urgency,status,expires_at)
                VALUES (101,11,'A+',1,0,'URGENT','OPEN',?)
                """, past);

        var anon = new SessionClient(port);

        var statsRes = anon.call("GET", "/api/public/stats", null);
        assertEquals(200, statsRes.statusCode(), statsRes.body());
        JsonNode statsJson = mapper.readTree(statsRes.body());
        Set<String> statsFields = new TreeSet<>();
        statsJson.propertyNames().forEach(statsFields::add);
        assertEquals(Set.of("activeRequests", "registeredDonors", "serverNow", "unitsFulfilled"), statsFields);
        assertEquals(1L, statsJson.get("activeRequests").asLong());
        assertEquals(1L, statsJson.get("registeredDonors").asLong());
        assertEquals(0L, statsJson.get("unitsFulfilled").asLong());
        assertTrue(OffsetDateTime.parse(statsJson.get("serverNow").asString()).getOffset().getTotalSeconds() == 5 * 3600);

        var emergenciesRes = anon.call("GET", "/api/public/emergencies", null);
        assertEquals(200, emergenciesRes.statusCode(), emergenciesRes.body());
        String rawEmergencies = emergenciesRes.body();
        assertFalse(rawEmergencies.contains("Bilal Raza"));
        assertFalse(rawEmergencies.contains("0300-7654321"));
        assertFalse(rawEmergencies.contains("SecretPatient"));
        assertFalse(rawEmergencies.contains("Karachi Trauma Center"));
        assertFalse(rawEmergencies.contains("03009998888"));

        JsonNode arr = mapper.readTree(rawEmergencies);
        assertTrue(arr.isArray());
        assertEquals(1, arr.size());
        JsonNode item = arr.get(0);
        Set<String> itemFields = new TreeSet<>();
        item.propertyNames().forEach(itemFields::add);
        assertEquals(Set.of("bloodGroup", "city", "requiredBy", "urgency"), itemFields);
        assertEquals("AB-", item.get("bloodGroup").asString());
        assertEquals("Karachi", item.get("city").asString());
        assertEquals("CRITICAL", item.get("urgency").asString());
        OffsetDateTime.parse(item.get("requiredBy").asString());
    }
}
