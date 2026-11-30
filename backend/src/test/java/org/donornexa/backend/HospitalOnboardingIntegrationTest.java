package org.donornexa.backend;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.donornexa.backend.dto.HospitalRegistrationRequest;
import org.donornexa.backend.service.HospitalService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.mock.web.MockMultipartFile;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:hospital-onboarding;DB_CLOSE_DELAY=-1",
        "spring.jpa.show-sql=false"
})
class HospitalOnboardingIntegrationTest {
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
    private HospitalService hospitals;

    private final JsonMapper mapper = JsonMapper.builder().build();

    @BeforeEach
    @AfterEach
    void cleanDatabaseAndFiles() throws IOException {
        jdbc.update("DELETE FROM hospitals");
        jdbc.update("DELETE FROM users");
        if (Files.exists(STORAGE)) {
            try (var files = Files.walk(STORAGE)) {
                files.filter(path -> !path.equals(STORAGE))
                        .sorted(Comparator.reverseOrder())
                        .forEach(HospitalOnboardingIntegrationTest::delete);
            }
        }
    }

    @AfterAll
    static void removeStorageDirectory() {
        delete(STORAGE);
    }

    @Test
    void validRegistrationStoresGeneratedPdfAndServerControlledPrivileges() throws Exception {
        SessionClient client = new SessionClient(port);
        String email = "  HOSPITAL." + UUID.randomUUID() + "@EXAMPLE.TEST  ";
        Map<String, String> fields = fields(email);
        fields.put("role", "ADMIN");
        fields.put("active", "false");
        fields.put("verificationStatus", "VERIFIED");
        fields.put("trustScore", "0");

        HttpResponse<String> response = client.multipart(
                "/api/hospitals/register", fields, "licence", "Original Licence.pdf",
                "application/pdf", pdf());

        assertEquals(201, response.statusCode(), response.body());
        JsonNode body = mapper.readTree(response.body());
        assertEquals("PENDING", body.get("verificationStatus").asString());
        assertEquals(100, body.get("trustScore").asInt());
        assertEquals("0300-1234567", body.get("phone").asString());
        assertEquals(email.trim().toLowerCase(), body.get("email").asString());
        assertFalse(response.body().contains("licenceFile"));
        assertFalse(response.body().contains("password"));

        long userId = body.get("userId").asLong();
        assertEquals("HOSPITAL", jdbc.queryForObject(
                "SELECT user_role FROM users WHERE id=?", String.class, userId));
        assertTrue(jdbc.queryForObject("SELECT active FROM users WHERE id=?", Boolean.class, userId));
        String hash = jdbc.queryForObject("SELECT password_hash FROM users WHERE id=?", String.class, userId);
        assertNotEquals(PASSWORD, hash);
        assertTrue(encoder.matches(PASSWORD, hash));

        String relative = jdbc.queryForObject(
                "SELECT licence_file FROM hospitals WHERE user_id=?", String.class, userId);
        assertTrue(relative.matches("licences/[0-9a-f-]{36}\\.pdf"), relative);
        assertTrue(Files.isRegularFile(STORAGE.resolve(relative)));
        assertFalse(relative.contains("Original"));

        client.login(body.get("email").asString(), PASSWORD);
        assertEquals(403, client.call("POST", "/api/requests", "{}").statusCode());
    }

    @Test
    void rejectsMissingCsrfAndInvalidFilesWithoutDatabaseOrFileMutations() throws Exception {
        SessionClient csrfClient = new SessionClient(port);
        csrfClient.refreshCsrf();
        String boundary = "missing-csrf";
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/hospitals/register"))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofString("--" + boundary + "--\r\n"))
                .build();
        assertEquals(403, HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString()).statusCode());

        for (InvalidFile invalid : new InvalidFile[] {
                new InvalidFile("empty.pdf", "application/pdf", new byte[0]),
                new InvalidFile("licence.txt", "application/pdf", pdf()),
                new InvalidFile("licence.pdf", "text/plain", pdf()),
                new InvalidFile("licence.pdf", "application/pdf", "not a pdf".getBytes()),
                new InvalidFile("encrypted.pdf", "application/pdf", encryptedPdf()),
                new InvalidFile("../licence.pdf", "application/pdf", pdf()),
                new InvalidFile("large.pdf", "application/pdf", new byte[2 * 1024 * 1024 + 1])
        }) {
            SessionClient client = new SessionClient(port);
            HttpResponse<String> response = client.multipart(
                    "/api/hospitals/register", fields(UUID.randomUUID() + "@example.test"),
                    "licence", invalid.name(), invalid.contentType(), invalid.content());
            assertEquals(400, response.statusCode(), invalid.name() + ": " + response.body());
        }

        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM hospitals", Long.class));
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM users", Long.class));
        assertEquals(0L, storedFileCount());
    }

    @Test
    void databaseFailureAfterStorageRollsBackRowsAndDeletesTheFile() throws Exception {
        var request = new HospitalRegistrationRequest(
                UUID.randomUUID() + "@example.test",
                PASSWORD,
                "Example Hospital",
                jdbc.queryForObject("SELECT MIN(id) FROM cities", Long.class),
                "0300-1234567",
                "X".repeat(101),
                new MockMultipartFile("licence", "licence.pdf", "application/pdf", pdf()));

        assertThrows(RuntimeException.class, () -> hospitals.register(request));
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM hospitals", Long.class));
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM users", Long.class));
        assertEquals(0L, storedFileCount());
    }

    @Test
    void duplicateEmailAndInvalidCityLeaveNoOrphanFile() throws Exception {
        String email = UUID.randomUUID() + "@example.test";
        SessionClient first = new SessionClient(port);
        assertEquals(201, first.multipart("/api/hospitals/register", fields(email),
                "licence", "licence.pdf", "application/pdf", pdf()).statusCode());
        assertEquals(1L, storedFileCount());

        SessionClient duplicate = new SessionClient(port);
        assertEquals(409, duplicate.multipart("/api/hospitals/register", fields(email),
                "licence", "licence.pdf", "application/pdf", pdf()).statusCode());
        Map<String, String> badCity = fields(UUID.randomUUID() + "@example.test");
        badCity.put("cityId", String.valueOf(Long.MAX_VALUE));
        SessionClient missing = new SessionClient(port);
        assertEquals(404, missing.multipart("/api/hospitals/register", badCity,
                "licence", "licence.pdf", "application/pdf", pdf()).statusCode());

        assertEquals(1L, storedFileCount());
        assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM hospitals", Long.class));
    }

    @Test
    void ownerAndAdminCanDownloadButDonorAndOtherHospitalCannotReadTargetLicence() throws Exception {
        String ownerEmail = UUID.randomUUID() + "@example.test";
        SessionClient registration = new SessionClient(port);
        JsonNode owner = mapper.readTree(registration.multipart(
                "/api/hospitals/register", fields(ownerEmail), "licence", "licence.pdf",
                "application/pdf", pdf()).body());
        long hospitalId = owner.get("id").asLong();

        SessionClient ownerClient = new SessionClient(port);
        ownerClient.login(ownerEmail, PASSWORD);
        HttpResponse<String> ownDownload = ownerClient.call("GET", "/api/hospitals/me/licence", null);
        assertEquals(200, ownDownload.statusCode(), ownDownload.body());
        assertEquals("application/pdf", ownDownload.headers().firstValue("Content-Type").orElseThrow());
        assertTrue(ownDownload.headers().firstValue("Content-Disposition").orElseThrow().contains("attachment"));
        assertEquals("nosniff", ownDownload.headers().firstValue("X-Content-Type-Options").orElseThrow());
        assertTrue(ownDownload.headers().firstValue("Cache-Control").orElseThrow().contains("no-store"));

        SessionClient otherRegistration = new SessionClient(port);
        String otherEmail = UUID.randomUUID() + "@example.test";
        assertEquals(201, otherRegistration.multipart("/api/hospitals/register", fields(otherEmail),
                "licence", "other.pdf", "application/pdf", pdf()).statusCode());
        SessionClient other = new SessionClient(port);
        other.login(otherEmail, PASSWORD);
        assertEquals(403, other.call("GET", "/api/admin/hospitals/" + hospitalId + "/licence", null).statusCode());

        SessionClient donor = new SessionClient(port);
        donor.login(createAccount("DONOR"), PASSWORD);
        assertEquals(403, donor.call("GET", "/api/hospitals/me/licence", null).statusCode());
        assertEquals(403, donor.call("GET", "/api/admin/hospitals/" + hospitalId + "/licence", null).statusCode());

        SessionClient admin = new SessionClient(port);
        admin.login(createAccount("ADMIN"), PASSWORD);
        assertEquals(200, admin.call("GET", "/api/admin/hospitals/" + hospitalId + "/licence", null).statusCode());
        assertEquals(404, admin.call("GET", "/api/admin/hospitals/" + Long.MAX_VALUE + "/licence", null).statusCode());
    }

    private Map<String, String> fields(String email) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("email", email);
        fields.put("password", PASSWORD);
        fields.put("name", "Example Hospital");
        fields.put("cityId", jdbc.queryForObject("SELECT MIN(id) FROM cities", Long.class).toString());
        fields.put("phone", "0300-1234567");
        fields.put("licenceNo", "LIC-2026-001");
        return fields;
    }

    private String createAccount(String role) {
        String email = UUID.randomUUID() + "@example.test";
        jdbc.update("INSERT INTO users(email,password_hash,user_role,active) VALUES(?,?,?,TRUE)",
                email, encoder.encode(PASSWORD), role);
        return email;
    }

    private long storedFileCount() throws IOException {
        if (!Files.exists(STORAGE)) {
            return 0;
        }
        try (var files = Files.walk(STORAGE)) {
            return files.filter(Files::isRegularFile).count();
        }
    }

    private static byte[] pdf() throws IOException {
        try (var document = new PDDocument(); var output = new ByteArrayOutputStream()) {
            document.addPage(new PDPage());
            document.save(output);
            return output.toByteArray();
        }
    }

    private static byte[] encryptedPdf() throws IOException {
        try (var document = new PDDocument(); var output = new ByteArrayOutputStream()) {
            document.addPage(new PDPage());
            var policy = new StandardProtectionPolicy("owner-password", "user-password", new AccessPermission());
            policy.setEncryptionKeyLength(128);
            document.protect(policy);
            document.save(output);
            return output.toByteArray();
        }
    }

    private static Path createStorageDirectory() {
        try {
            return Files.createTempDirectory("donornexa-hospital-test-");
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static void delete(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private record InvalidFile(String name, String contentType, byte[] content) {
    }
}
