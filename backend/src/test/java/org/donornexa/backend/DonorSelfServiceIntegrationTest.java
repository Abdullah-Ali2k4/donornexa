package org.donornexa.backend;

import org.donornexa.backend.service.DonorService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:donor-self-service;DB_CLOSE_DELAY=-1",
        "spring.jpa.show-sql=false",
        "donornexa.eligibility.cooldown-days=90"
})
class DonorSelfServiceIntegrationTest {
    private static final Path STORAGE = createStorageDirectory();
    private static final String PASSWORD = "StrongPass123";

    @DynamicPropertySource
    static void storageProperty(DynamicPropertyRegistry registry) {
        registry.add("donornexa.storage.root", () -> STORAGE.toString());
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder encoder;

    @Autowired
    private DonorService donors;

    @Autowired
    private TransactionTemplate transactions;

    private final JsonMapper mapper = JsonMapper.builder().build();

    @AfterEach
    void clean() throws IOException {
        jdbc.update("DELETE FROM audit_logs");
        jdbc.update("DELETE FROM donations");
        jdbc.update("DELETE FROM request_matches");
        jdbc.update("DELETE FROM blood_inventory");
        jdbc.update("DELETE FROM blood_requests");
        jdbc.update("DELETE FROM hospitals");
        jdbc.update("DELETE FROM donors");
        jdbc.update("DELETE FROM users");
        clearStorage();
    }

    @AfterAll
    static void removeStorage() {
        delete(STORAGE);
    }

    @Test
    void ownProfileShowsCooldownAndAvailabilityCanBeChanged() throws Exception {
        Account donor = createDonor(null, true);
        SessionClient client = login(donor.email());

        HttpResponse<String> missingCsrf = new SessionClient(port).raw(
                "PATCH", "/api/donors/me/availability", "{\"available\":false}",
                "application/json", null);
        assertEquals(403, missingCsrf.statusCode());
        assertTrue(jdbc.queryForObject("SELECT available FROM donors WHERE id=?", Boolean.class, donor.donorId()));

        JsonNode profile = body(client.call("GET", "/api/donors/me", null));
        assertTrue(profile.get("eligibleAgainOn").isNull());
        assertTrue(profile.get("cooldownEligible").asBoolean());
        assertFalse(profile.get("hasPhoto").asBoolean());

        JsonNode unavailable = body(client.call(
                "PATCH", "/api/donors/me/availability", "{\"available\":false}"));
        assertFalse(unavailable.get("available").asBoolean());
        assertFalse(jdbc.queryForObject("SELECT available FROM donors WHERE id=?", Boolean.class, donor.donorId()));

        LocalDate donated = LocalDate.now().minusDays(89);
        jdbc.update("UPDATE donors SET last_donation_date=? WHERE id=?", donated, donor.donorId());
        JsonNode coolingDown = body(client.call("GET", "/api/donors/me", null));
        assertEquals(donated.plusDays(90).toString(), coolingDown.get("eligibleAgainOn").asString());
        assertFalse(coolingDown.get("cooldownEligible").asBoolean());

        jdbc.update("UPDATE donors SET last_donation_date=? WHERE id=?",
                LocalDate.now().minusDays(90), donor.donorId());
        assertTrue(body(client.call("GET", "/api/donors/me", null))
                .get("cooldownEligible").asBoolean());
    }

    @Test
    void donationHistoryReturnsOnlyCompletedRowsNewestFirstAndAwardsBadges() throws Exception {
        Account donor = createDonor(null, true);
        long hospitalUserId = createUser("HOSPITAL");
        long cityId = jdbc.queryForObject("SELECT MIN(id) FROM cities", Long.class);
        jdbc.update("INSERT INTO hospitals(user_id,name,city_id,phone,verification_status) VALUES(?,?,?,?,?)",
                hospitalUserId, "History Hospital", cityId, "03001234567", "VERIFIED");
        long hospitalId = jdbc.queryForObject("SELECT id FROM hospitals WHERE user_id=?", Long.class, hospitalUserId);
        SessionClient historyClient = login(donor.email());

        for (int index = 0; index < 11; index++) {
            jdbc.update("""
                    INSERT INTO blood_requests(hospital_id,blood_group,units_needed,urgency,status,expires_at)
                    VALUES(?, 'A+', 1, 'NORMAL', 'FULFILLED', CURRENT_TIMESTAMP + INTERVAL '1' DAY)
                    """, hospitalId);
            long requestId = jdbc.queryForObject("SELECT MAX(id) FROM blood_requests", Long.class);
            String matchStatus = index == 10 ? "ACCEPTED" : "COMPLETED";
            jdbc.update("INSERT INTO request_matches(request_id,donor_id,score,status) VALUES(?,?,?,?)",
                    requestId, donor.donorId(), 90, matchStatus);
            long matchId = jdbc.queryForObject("SELECT MAX(id) FROM request_matches", Long.class);
            jdbc.update("INSERT INTO donations(match_id,units,donated_on,verified_by) VALUES(?,?,?,?)",
                    matchId, 1, LocalDate.of(2026, 1, 1).plusDays(index), hospitalUserId);

            if (index == 0) {
                JsonNode first = body(historyClient.call("GET", "/api/donors/me/donations", null));
                assertEquals(1, first.get("totalDonations").asInt());
                assertEquals(1, first.get("badges").size());
            } else if (index == 4) {
                JsonNode fifth = body(historyClient.call("GET", "/api/donors/me/donations", null));
                assertEquals(5, fifth.get("totalDonations").asInt());
                assertEquals(2, fifth.get("badges").size());
            }
        }

        JsonNode history = body(historyClient.call("GET", "/api/donors/me/donations", null));
        assertEquals(10, history.get("totalDonations").asInt());
        assertEquals("1st", history.get("badges").get(0).asString());
        assertEquals("5th", history.get("badges").get(1).asString());
        assertEquals("10th", history.get("badges").get(2).asString());
        assertEquals(10, history.get("donations").size());
        assertEquals("2026-01-10", history.get("donations").get(0).get("donatedOn").asString());
        assertEquals("History Hospital", history.get("donations").get(0).get("hospitalName").asString());
        assertEquals("A+", history.get("donations").get(0).get("bloodGroup").asString());
    }

    @Test
    void photoUploadValidatesContentAndReplacementIsTransactional() throws Exception {
        Account donor = createDonor(null, true);
        SessionClient client = login(donor.email());
        byte[] png = image("png");
        byte[] jpeg = image("jpg");

        assertEquals(204, client.multipart("PUT", "/api/donors/me/photo", Map.of(),
                "photo", "profile.png", "image/png", png).statusCode());
        String firstPath = photoPath(donor.donorId());
        assertTrue(firstPath.matches("photos/[0-9a-f-]{36}\\.png"));
        assertTrue(Files.isRegularFile(STORAGE.resolve(firstPath)));

        HttpResponse<String> download = client.call("GET", "/api/donors/me/photo", null);
        assertEquals(200, download.statusCode());
        assertEquals("image/png", download.headers().firstValue("Content-Type").orElseThrow());
        assertTrue(download.headers().firstValue("Content-Disposition").orElseThrow().contains("inline"));
        assertEquals("nosniff", download.headers().firstValue("X-Content-Type-Options").orElseThrow());
        assertTrue(download.headers().firstValue("Cache-Control").orElseThrow().contains("no-store"));

        assertEquals(204, client.multipart("PUT", "/api/donors/me/photo", Map.of(),
                "photo", "profile.jpg", "image/jpeg", jpeg).statusCode());
        String secondPath = photoPath(donor.donorId());
        assertFalse(Files.exists(STORAGE.resolve(firstPath)));
        assertTrue(Files.exists(STORAGE.resolve(secondPath)));

        MockMultipartFile rollbackPhoto = new MockMultipartFile(
                "photo", "rollback.png", "image/png", png);
        assertThrows(RuntimeException.class, () -> transactions.executeWithoutResult(status -> {
            donors.updatePhoto(donor.userId(), rollbackPhoto);
            throw new RuntimeException("force rollback");
        }));
        assertEquals(secondPath, photoPath(donor.donorId()));
        assertTrue(Files.exists(STORAGE.resolve(secondPath)));
        assertEquals(1, storedPhotoCount());
    }

    @Test
    void invalidPhotosAndWrongRolesAreRejected() throws Exception {
        Account donor = createDonor(null, true);
        SessionClient client = login(donor.email());
        byte[] png = image("png");

        for (InvalidPhoto photo : new InvalidPhoto[] {
                new InvalidPhoto("empty.png", "image/png", new byte[0]),
                new InvalidPhoto("fake.png", "image/png", "not an image".getBytes()),
                new InvalidPhoto("profile.gif", "image/gif", png),
                new InvalidPhoto("profile.jpg", "image/jpeg", png),
                new InvalidPhoto("../profile.png", "image/png", png),
                new InvalidPhoto("large.png", "image/png", new byte[2 * 1024 * 1024 + 1])
        }) {
            HttpResponse<String> response = client.multipart("PUT", "/api/donors/me/photo", Map.of(),
                    "photo", photo.name(), photo.contentType(), photo.content());
            assertEquals(400, response.statusCode(), photo.name() + ": " + response.body());
        }
        assertEquals(0, storedPhotoCount());
        assertEquals(404, client.call("GET", "/api/donors/me/photo", null).statusCode());

        SessionClient hospital = login(createUserAccount("HOSPITAL"));
        assertEquals(403, hospital.call("GET", "/api/donors/me", null).statusCode());
        assertEquals(403, hospital.multipart("PUT", "/api/donors/me/photo", Map.of(),
                "photo", "profile.png", "image/png", png).statusCode());
    }

    private Account createDonor(LocalDate lastDonationDate, boolean available) {
        String email = createUserAccount("DONOR");
        long userId = jdbc.queryForObject("SELECT id FROM users WHERE email=?", Long.class, email);
        long cityId = jdbc.queryForObject("SELECT MIN(id) FROM cities", Long.class);
        jdbc.update("""
                INSERT INTO donors(user_id,blood_group,city_id,weight_kg,date_of_birth,available,last_donation_date)
                VALUES(?, 'A+', ?, 70, '2000-01-01', ?, ?)
                """, userId, cityId, available, lastDonationDate);
        long donorId = jdbc.queryForObject("SELECT id FROM donors WHERE user_id=?", Long.class, userId);
        return new Account(userId, donorId, email);
    }

    private String createUserAccount(String role) {
        String email = UUID.randomUUID() + "@example.test";
        jdbc.update("INSERT INTO users(email,password_hash,user_role,active,name) VALUES(?,?,?,TRUE,?)",
                email, encoder.encode(PASSWORD), role, role + " User");
        return email;
    }

    private long createUser(String role) {
        String email = createUserAccount(role);
        return jdbc.queryForObject("SELECT id FROM users WHERE email=?", Long.class, email);
    }

    private SessionClient login(String email) throws Exception {
        SessionClient client = new SessionClient(port);
        client.login(email, PASSWORD);
        return client;
    }

    private JsonNode body(HttpResponse<String> response) throws Exception {
        assertEquals(200, response.statusCode(), response.body());
        return mapper.readTree(response.body());
    }

    private String photoPath(long donorId) {
        return jdbc.queryForObject("SELECT photo FROM donors WHERE id=?", String.class, donorId);
    }

    private int storedPhotoCount() throws IOException {
        if (!Files.exists(STORAGE.resolve("photos"))) {
            return 0;
        }
        try (var files = Files.list(STORAGE.resolve("photos"))) {
            return (int) files.filter(Files::isRegularFile).count();
        }
    }

    private static byte[] image(String format) throws IOException {
        BufferedImage image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, format, output);
        return output.toByteArray();
    }

    private static Path createStorageDirectory() {
        try {
            return Files.createTempDirectory("donornexa-donor-self-service-");
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private static void clearStorage() throws IOException {
        if (!Files.exists(STORAGE)) {
            return;
        }
        try (var files = Files.walk(STORAGE)) {
            files.filter(path -> !path.equals(STORAGE))
                    .sorted(Comparator.reverseOrder())
                    .forEach(DonorSelfServiceIntegrationTest::delete);
        }
    }

    private static void delete(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
        }
    }

    private record Account(long userId, long donorId, String email) {
    }

    private record InvalidPhoto(String name, String contentType, byte[] content) {
    }
}
