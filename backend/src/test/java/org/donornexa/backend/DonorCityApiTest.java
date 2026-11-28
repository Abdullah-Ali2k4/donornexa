package org.donornexa.backend;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DonorCityApiTest {
    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    private final HttpClient client = HttpClient.newHttpClient();
    private final JsonMapper mapper = JsonMapper.builder().build();

    private HttpResponse<String> call(String method, String path, String body) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void supportsCitySelectionAndPreservesProfilesOnInvalidCity() throws Exception {
        var citiesResponse = call("GET", "/api/cities", null);
        assertEquals(200, citiesResponse.statusCode());
        JsonNode cities = mapper.readTree(citiesResponse.body());
        assertTrue(cities.size() >= 10);
        for (int i = 1; i < cities.size(); i++) {
            assertTrue(cities.get(i - 1).get("name").asString()
                    .compareTo(cities.get(i).get("name").asString()) <= 0);
        }
        long firstCity = cities.get(0).get("id").asLong();
        long secondCity = cities.get(1).get("id").asLong();
        String email = UUID.randomUUID() + "@example.test";
        String registration = """
                {"email":"%s","password":"StrongPass123","bloodGroup":"A+","cityId":%d,
                 "weightKg":70,"dateOfBirth":"2000-01-01","available":true,
                 "name":"Test Donor","phone":"03001234567"}
                """.formatted(email, firstCity);
        var created = call("POST", "/api/donors", registration);
        assertEquals(201, created.statusCode(), created.body());
        JsonNode profile = mapper.readTree(created.body());
        long donorId = profile.get("id").asLong();
        long userId = profile.get("userId").asLong();
        String path = "/api/donors/" + donorId;
        try {
            assertEquals(path, created.headers().firstValue("Location").orElseThrow());
            assertEquals(firstCity, profile.get("cityId").asLong());
            assertFalse(profile.has("passwordHash"));
            assertFalse(profile.has("password"));
            assertEquals(200, call("GET", path, null).statusCode());
            assertEquals(409, call("POST", "/api/donors", registration).statusCode());

            String update = """
                    {"bloodGroup":"O-","cityId":%d,"weightKg":72.5,
                     "dateOfBirth":"2000-01-01","available":false}
                    """;
            var updated = call("PUT", path, update.formatted(secondCity));
            assertEquals(200, updated.statusCode(), updated.body());
            var saved = mapper.readTree(call("GET", path, null).body());
            assertEquals(secondCity, saved.get("cityId").asLong());
            assertEquals(cities.get(1).get("name").asString(), saved.get("city").asString());
            assertEquals("Test Donor", saved.get("name").asString());
            assertEquals("0300-1234567", saved.get("phone").asString());
            assertFalse(saved.get("available").asBoolean());
            assertEquals(404, call("PUT", path, update.formatted(Long.MAX_VALUE)).statusCode());
            assertEquals(secondCity, mapper.readTree(call("GET", path, null).body()).get("cityId").asLong());
            assertEquals(400, call("PUT", path, update.formatted(0)).statusCode());

            long usersBefore = jdbc.queryForObject("SELECT COUNT(*) FROM users", Long.class);
            long donorsBefore = jdbc.queryForObject("SELECT COUNT(*) FROM donors", Long.class);
            String badCityRegistration = registration.replace(email, "missing-" + email)
                    .replace("\"cityId\":" + firstCity, "\"cityId\":" + Long.MAX_VALUE);
            assertEquals(404, call("POST", "/api/donors", badCityRegistration).statusCode());
            assertEquals(usersBefore, jdbc.queryForObject("SELECT COUNT(*) FROM users", Long.class));
            assertEquals(donorsBefore, jdbc.queryForObject("SELECT COUNT(*) FROM donors", Long.class));
            assertEquals(400, call("POST", "/api/donors", registration.replace("\"cityId\":" + firstCity,
                    "\"city\":\"Lahore\"")).statusCode());
        } finally {
            jdbc.update("DELETE FROM users WHERE id = ?", userId);
        }
    }
}
