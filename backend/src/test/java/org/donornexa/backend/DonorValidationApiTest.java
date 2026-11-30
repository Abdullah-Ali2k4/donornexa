package org.donornexa.backend;

import org.donornexa.backend.repository.CityRepository;
import org.donornexa.backend.repository.UserRepository;
import org.donornexa.backend.validation.InputPatterns;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.http.HttpResponse;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:input-validation;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE")
class DonorValidationApiTest {

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private CityRepository cities;

    @Autowired
    private UserRepository users;

    private SessionClient client;
    private final JsonMapper mapper = JsonMapper.builder().build();

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM users");
    }

    private long cityId() {
        return cities.findAllByOrderByNameAsc().getFirst().getId();
    }

    private HttpResponse<String> call(String method, String path, String body) throws Exception {
        if (client == null) {
            client = new SessionClient(port);
        }
        return client.call(method, path, body);
    }

    private String registrationJson(String email, String phone, String cnic) {
        String phoneField = phone == null ? "null" : "\"" + phone + "\"";
        String cnicField = cnic == null ? "null" : "\"" + cnic + "\"";
        return """
                {"email":"%s","password":"StrongPass123","bloodGroup":"A+","cityId":%d,
                 "weightKg":70,"dateOfBirth":"2000-01-01","available":true,
                 "name":"Validation Donor","phone":%s,"cnic":%s}
                """.formatted(email, cityId(), phoneField, cnicField);
    }

    @Test
    void storesCanonicalDigitsAndDisplaysHyphensForCnicAndMobile() throws Exception {
        String email = UUID.randomUUID() + "@example.test";
        var created = call("POST", "/api/donors",
                registrationJson(email, "0300-1234567", "35202-1234567-1"));
        assertEquals(201, created.statusCode(), created.body());

        JsonNode body = mapper.readTree(created.body());
        long donorId = body.get("id").asLong();
        assertEquals("35202-1234567-1", body.get("cnic").asString());
        assertEquals("0300-1234567", body.get("phone").asString());

        String storedCnic = jdbc.queryForObject(
                "SELECT cnic FROM donors WHERE id = ?", String.class, donorId);
        String storedPhone = jdbc.queryForObject(
                "SELECT phone FROM donors WHERE id = ?", String.class, donorId);
        assertEquals("3520212345671", storedCnic);
        assertEquals("03001234567", storedPhone);

        String unhyphenatedEmail = UUID.randomUUID() + "@example.test";
        var second = call("POST", "/api/donors",
                registrationJson(unhyphenatedEmail, "03119876543", "3520299999991"));
        assertEquals(201, second.statusCode(), second.body());
        JsonNode secondBody = mapper.readTree(second.body());
        assertEquals("35202-9999999-1", secondBody.get("cnic").asString());
        assertEquals("0311-9876543", secondBody.get("phone").asString());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "35202-1234x567-1",
            "352021234567a",
            "35202-123456-1",
            "35202123456712",
            "3520-21234567-1",
            "35202-12345671",
            ""
    })
    void rejectsInvalidCnicWith400AndWithoutEchoingValue(String badCnic) throws Exception {
        String email = UUID.randomUUID() + "@example.test";
        var res = call("POST", "/api/donors", registrationJson(email, "03001234567", badCnic));
        assertEquals(400, res.statusCode(), res.body());
        assertTrue(res.body().contains("#####-#######-#"), res.body());
        if (!badCnic.isBlank()) {
            assertFalse(res.body().contains(badCnic), res.body());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "04001234567",
            "0300123456",
            "0300123456a",
            "030-01234567",
            ""
    })
    void rejectsInvalidMobileWith400AndWithoutEchoingValue(String badMobile) throws Exception {
        String email = UUID.randomUUID() + "@example.test";
        var res = call("POST", "/api/donors", registrationJson(email, badMobile, "35202-1234567-1"));
        assertEquals(400, res.statusCode(), res.body());
        assertTrue(res.body().contains("03XX-XXXXXXX"), res.body());
        if (!badMobile.isBlank()) {
            assertFalse(res.body().contains(badMobile), res.body());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"not-an-email", "a@b", "@example.com", "a b@example.com", ""})
    void rejectsInvalidEmailServerSideWith400(String badEmail) throws Exception {
        var res = call("POST", "/api/donors", registrationJson(badEmail, "03001234567", null));
        assertEquals(400, res.statusCode(), res.body());
    }

    @Test
    void enforcesConsistentEmailCasePolicyOnRegisterLoginAndDuplicateCheck() throws Exception {
        var created = call("POST", "/api/donors",
                registrationJson("  Upper.Case@Example.COM  ", "03001234567", null));
        assertEquals(201, created.statusCode(), created.body());
        JsonNode body = mapper.readTree(created.body());
        assertEquals("upper.case@example.com", body.get("email").asString());

        assertTrue(users.findByEmailIgnoreCase(InputPatterns.normalizeEmail("UPPER.CASE@EXAMPLE.COM")).isPresent());

        // Login with lower-case + surrounding whitespace succeeds identically to registration.
        var loginClient = new SessionClient(port);
        loginClient.login("  upper.case@example.com ", "StrongPass123");
        var me = loginClient.call("GET", "/api/me", null);
        assertEquals(200, me.statusCode(), me.body());
        assertEquals("upper.case@example.com", mapper.readTree(me.body()).get("email").asString());

        var duplicate = call("POST", "/api/donors",
                registrationJson("upper.case@example.com", "03001234568", null));
        assertEquals(409, duplicate.statusCode(), duplicate.body());
    }

    @Test
    void rejectsDuplicateCanonicalCnicAcrossFormatsWith409AndAllowsNullCnic() throws Exception {
        var first = call("POST", "/api/donors",
                registrationJson(UUID.randomUUID() + "@example.test", "03001234567", "35202-1234567-1"));
        assertEquals(201, first.statusCode(), first.body());

        var duplicate = call("POST", "/api/donors",
                registrationJson(UUID.randomUUID() + "@example.test", "03001234568", "3520212345671"));
        assertEquals(409, duplicate.statusCode(), duplicate.body());
        assertFalse(duplicate.body().contains("3520212345671"), duplicate.body());

        var nullOne = call("POST", "/api/donors",
                registrationJson(UUID.randomUUID() + "@example.test", null, null));
        var nullTwo = call("POST", "/api/donors",
                registrationJson(UUID.randomUUID() + "@example.test", null, null));
        assertEquals(201, nullOne.statusCode(), nullOne.body());
        assertEquals(201, nullTwo.statusCode(), nullTwo.body());
    }

    @Test
    void validatesAndChecksUniquenessOnDonorUpdate() throws Exception {
        var first = call("POST", "/api/donors",
                registrationJson(UUID.randomUUID() + "@example.test", "03001234567", "35202-1234567-1"));
        assertEquals(201, first.statusCode(), first.body());

        String secondEmail = UUID.randomUUID() + "@example.test";
        var second = call("POST", "/api/donors",
                registrationJson(secondEmail, "03001234568", "35202-7654321-2"));
        assertEquals(201, second.statusCode(), second.body());
        long secondId = mapper.readTree(second.body()).get("id").asLong();

        var authed = new SessionClient(port);
        authed.login(secondEmail, "StrongPass123");

        String updateWithOwnCnic = """
                {"bloodGroup":"O-","cityId":%d,"weightKg":72,"dateOfBirth":"2000-01-01",
                 "available":true,"name":"Updated","phone":"0312-7654321","cnic":"3520276543212"}
                """.formatted(cityId());
        var ok = authed.call("PUT", "/api/donors/" + secondId, updateWithOwnCnic);
        assertEquals(200, ok.statusCode(), ok.body());
        assertEquals("0312-7654321", mapper.readTree(ok.body()).get("phone").asString());
        assertEquals("35202-7654321-2", mapper.readTree(ok.body()).get("cnic").asString());

        String updateWithFirstCnic = """
                {"bloodGroup":"O-","cityId":%d,"weightKg":72,"dateOfBirth":"2000-01-01",
                 "available":true,"name":"Updated","phone":"0312-7654321","cnic":"3520212345671"}
                """.formatted(cityId());
        assertEquals(409, authed.call("PUT", "/api/donors/" + secondId, updateWithFirstCnic).statusCode());

        String updateWithBadCnic = """
                {"bloodGroup":"O-","cityId":%d,"weightKg":72,"dateOfBirth":"2000-01-01",
                 "available":true,"name":"Updated","phone":"0312-7654321","cnic":"3520-27654321-2"}
                """.formatted(cityId());
        assertEquals(400, authed.call("PUT", "/api/donors/" + secondId, updateWithBadCnic).statusCode());
    }
}
