package org.donornexa.backend;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.HttpCookie;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:security-tests;DB_CLOSE_DELAY=-1",
        "spring.jpa.show-sql=false"
})
@Import(SessionSecurityTest.ProtectedRoutes.class)
class SessionSecurityTest {
    private static final String PASSWORD = "StrongPass123";
    private final JsonMapper mapper = JsonMapper.builder().build();
    private final List<Long> accounts = new ArrayList<>();

    @LocalServerPort
    private int port;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private ProtectedRoutes routes;

    @AfterEach
    void cleanFixtures() {
        accounts.forEach(id -> jdbc.update("DELETE FROM users WHERE id=?", id));
        routes.calls.set(0);
    }

    @Test
    void publicRoutesAndSecurityErrorsHaveTheExpectedContract() throws Exception {
        var client = new SessionClient(port);
        assertEquals(200, client.call("GET", "/api/cities", null).statusCode());
        var csrf = client.refreshCsrf();
        var json = mapper.readTree(csrf.body());
        assertFalse(json.get("token").asString().isBlank());
        assertEquals("X-CSRF-TOKEN", json.get("headerName").asString());
        assertEquals("_csrf", json.get("parameterName").asString());
        assertTrue(csrf.headers().firstValue("Cache-Control").orElseThrow().contains("no-store"));
        String cookie = csrf.headers().firstValue("Set-Cookie").orElseThrow();
        assertTrue(cookie.contains("HttpOnly"));
        assertTrue(cookie.contains("SameSite=Lax"));
        assertFalse(cookie.contains("Secure"));
        assertError(client.call("GET", "/api/me", null), 401, "/api/me");
        assertError(client.call("POST", "/api/requests", "{}"), 401, "/api/requests");
        var html = client.call("GET", "/admin/probe", null);
        assertEquals(401, html.statusCode());
        assertTrue(html.headers().firstValue("Content-Type").orElseThrow().startsWith("text/html"));
        assertTrue(html.body().contains("Sign in"));
        assertFalse(html.body().contains("Exception"));
        // Missing future/public pages reach MVC rather than requiring authentication.
        for (String path : List.of("/", "/login", "/register", "/assets/missing.js",
                "/api/public/stats", "/api/public/emergencies")) {
            int status = client.call("GET", path, null).statusCode();
            assertTrue(status == 200 || status == 404, path + ": " + status);
        }
        // The public route is reached; JSON is rejected because registration is multipart.
        assertEquals(415, client.call("POST", "/api/hospitals/register", "{}").statusCode());
    }

    @Test
    void loginNormalizesEmailMigratesSessionAndLogoutRevokesIt() throws Exception {
        var client = new SessionClient(port);
        var donor = register(client, "  " + email().toUpperCase(java.util.Locale.ROOT) + "  ", "");
        String email = donor.get("email").asString();
        assertEquals(email.trim().toLowerCase(java.util.Locale.ROOT), email);
        client.refreshCsrf();
        String oldSession = client.sessionId();
        String oldToken = client.token();
        assertEquals(204, client.loginAttempt("  " + email.toUpperCase(java.util.Locale.ROOT) + "  ", PASSWORD).statusCode());
        assertNotEquals(oldSession, client.sessionId());
        assertEquals(401, getWithSession("/api/me", oldSession).statusCode());
        var me = mapper.readTree(client.call("GET", "/api/me", null).body());
        assertEquals(donor.get("userId").asLong(), me.get("userId").asLong());
        assertEquals(email, me.get("email").asString());
        assertEquals("DONOR", me.get("role").asString());
        assertEquals(3, me.size());
        assertError(client.raw("POST", "/api/logout", null, "application/json", oldToken), 403, "/api/logout");
        client.refreshCsrf();
        String authenticatedSession = client.sessionId();
        assertError(client.raw("POST", "/api/logout", null, "application/json", null), 403, "/api/logout");
        var logout = client.call("POST", "/api/logout", null);
        assertEquals(204, logout.statusCode());
        assertTrue(logout.headers().allValues("Set-Cookie").stream()
                .flatMap(value -> HttpCookie.parse(value).stream())
                .anyMatch(cookie -> cookie.getName().equals("JSESSIONID") && cookie.getMaxAge() == 0),
                logout.headers().toString());
        assertEquals(401, getWithSession("/api/me", authenticatedSession).statusCode());
        assertEquals(401, client.call("GET", "/api/me", null).statusCode());
        client.login(email, PASSWORD); // Obtains a new token/session after logout.
        assertEquals(200, client.call("GET", "/api/me", null).statusCode());
    }

    @Test
    void wrongMissingAndInactiveAccountsReturnTheSameGenericLoginError() throws Exception {
        long id = account("DONOR", true);
        String email = emailFor(id);
        var client = new SessionClient(port);
        var wrong = client.loginAttempt(email, "wrong-password");
        var missing = client.loginAttempt(email(), PASSWORD);
        jdbc.update("UPDATE users SET active=FALSE WHERE id=?", id);
        var inactive = client.loginAttempt(email, PASSWORD);
        for (var result : List.of(wrong, missing, inactive)) {
            assertError(result, 401, "/api/login");
            assertEquals(wrong.body(), result.body());
            assertEquals("Invalid email or password", mapper.readTree(result.body()).get("message").asString());
        }
    }

    @Test
    void csrfProtectsLoginRegistrationAndProfileUpdatesWithoutMutations() throws Exception {
        var client = new SessionClient(port);
        String registration = registration(email(), "");
        long before = jdbc.queryForObject("SELECT COUNT(*) FROM users", Long.class);
        assertError(client.raw("POST", "/api/donors", registration, "application/json", null), 403, "/api/donors");
        client.refreshCsrf();
        assertError(client.raw("POST", "/api/donors", registration, "application/json", "invalid"), 403, "/api/donors");
        assertEquals(before, jdbc.queryForObject("SELECT COUNT(*) FROM users", Long.class));
        assertError(client.raw("POST", "/api/login", "email=x&password=y",
                "application/x-www-form-urlencoded", null), 403, "/api/login");
        var donor = register(client, email(), "");
        client.login(donor.get("email").asString(), PASSWORD);
        String path = "/api/donors/" + donor.get("id").asLong();
        var original = client.call("GET", path, null).body();
        assertError(client.raw("PUT", path, update(), "application/json", null), 403, path);
        assertError(client.raw("PUT", path, update(), "application/json", "invalid"), 403, path);
        assertEquals(original, client.call("GET", path, null).body());
        assertEquals(200, client.call("PUT", path, update()).statusCode());
    }

    @Test
    void donorOwnershipIsScopedAndRegistrationCannotEscalatePrivileges() throws Exception {
        var a = new SessionClient(port);
        var donorA = register(a, email(), ",\"role\":\"ADMIN\",\"active\":false,\"verificationStatus\":\"VERIFIED\"");
        var b = new SessionClient(port);
        var donorB = register(b, email(), "");
        long userId = donorA.get("userId").asLong();
        assertEquals("DONOR", jdbc.queryForObject("SELECT user_role FROM users WHERE id=?", String.class, userId));
        assertTrue(jdbc.queryForObject("SELECT active FROM users WHERE id=?", Boolean.class, userId));
        String hash = jdbc.queryForObject("SELECT password_hash FROM users WHERE id=?", String.class, userId);
        assertNotEquals(PASSWORD, hash);
        assertTrue(encoder.matches(PASSWORD, hash));
        a.login(donorA.get("email").asString(), PASSWORD);
        String own = "/api/donors/" + donorA.get("id").asLong();
        String other = "/api/donors/" + donorB.get("id").asLong();
        assertEquals(200, a.call("GET", own, null).statusCode());
        assertEquals(200, a.call("PUT", own, update()).statusCode());
        for (String method : List.of("GET", "PUT")) {
            assertError(a.call(method, other, method.equals("PUT") ? update() : null), 404, other);
            String missing = "/api/donors/" + Long.MAX_VALUE;
            assertError(a.call(method, missing, method.equals("PUT") ? update() : null), 404, missing);
        }
        assertTrue(jdbc.queryForObject("SELECT available FROM donors WHERE id=?", Boolean.class, donorB.get("id").asLong()));
        var admin = new SessionClient(port);
        admin.login(emailFor(account("ADMIN", true)), PASSWORD);
        assertError(admin.call("GET", own, null), 403, own);
        assertError(admin.call("PUT", own, update()), 403, own);
    }

    @Test
    void rolesAndHospitalVerificationGuardFutureWorkflows() throws Exception {
        var donor = new SessionClient(port);
        donor.login(emailFor(account("DONOR", true)), PASSWORD);
        for (String path : List.of("/api/requests", "/api/requests/1/cancel", "/api/requests/1/close")) {
            assertError(donor.call("POST", path, "{}"), 403, path);
        }
        assertError(donor.call("GET", "/api/admin/probe", null), 403, "/api/admin/probe");
        assertEquals(403, donor.call("GET", "/admin/probe", null).statusCode());
        assertEquals(403, donor.call("GET", "/hospital/probe", null).statusCode());
        assertEquals(200, donor.call("GET", "/donor/probe", null).statusCode());
        assertEquals(0, routes.calls.get());
        // Real MatchResponseController handles /accept and /decline; 409 proves DONOR passed RBAC.
        assertEquals(409, donor.call("POST", "/api/requests/1/accept", "{}").statusCode());
        assertEquals(409, donor.call("POST", "/api/requests/1/decline", "{}").statusCode());

        for (String status : List.of("PENDING", "REJECTED", "VERIFIED")) {
            long id = account("HOSPITAL", true);
            jdbc.update("INSERT INTO hospitals(user_id,name,city_id,phone,verification_status) VALUES(?,?,?,?,?)",
                    id, "Test Hospital", cityId(), "03001234567", status);
            var hospital = new SessionClient(port);
            hospital.login(emailFor(id), PASSWORD);
            assertEquals(200, hospital.call("GET", "/hospital/probe", null).statusCode());
            int expectedStub = status.equals("VERIFIED") ? 204 : 403;
            // Real BloodRequestController handles POST /api/requests; VERIFIED fails validation (400) on {}.
            int expectedCreate = status.equals("VERIFIED") ? 400 : 403;
            assertEquals(expectedCreate, hospital.call("POST", "/api/requests", "{}").statusCode(),
                    status + "/api/requests");
            for (String path : List.of("/api/requests/1/cancel", "/api/requests/1/close")) {
                assertEquals(expectedStub, hospital.call("POST", path, "{}").statusCode(), status + path);
            }
            assertError(hospital.call("POST", "/api/requests/1/accept", "{}"), 403, "/api/requests/1/accept");
            jdbc.update("UPDATE hospitals SET verification_status='REJECTED' WHERE user_id=?", id);
            assertEquals(403, hospital.call("POST", "/api/requests", "{}").statusCode());
        }
        long adminId = account("ADMIN", true);
        var admin = new SessionClient(port);
        admin.login(emailFor(adminId), PASSWORD);
        assertEquals(200, admin.call("GET", "/api/admin/probe", null).statusCode());
        assertEquals(200, admin.call("GET", "/admin/probe", null).statusCode());
        jdbc.update("UPDATE users SET user_role='DONOR' WHERE id=?", adminId);
        assertError(admin.call("GET", "/api/admin/probe", null), 403, "/api/admin/probe");
        assertEquals("DONOR", mapper.readTree(admin.call("GET", "/api/me", null).body()).get("role").asString());
    }

    @Test
    void blockedAndDeletedAccountsImmediatelyLoseTheirSessions() throws Exception {
        for (boolean delete : List.of(false, true)) {
            long id = account("DONOR", true);
            String email = emailFor(id);
            var client = new SessionClient(port);
            client.login(email, PASSWORD);
            String session = client.sessionId();
            jdbc.update(delete ? "DELETE FROM users WHERE id=?" : "UPDATE users SET active=FALSE WHERE id=?", id);
            assertError(client.call("GET", "/api/me", null), 401, "/api/me");
            assertEquals(401, getWithSession("/api/me", session).statusCode());
            assertEquals(401, client.loginAttempt(email, PASSWORD).statusCode());
        }
    }

    private void assertError(HttpResponse<String> response, int status, String path) {
        assertEquals(status, response.statusCode(), response.body());
        assertTrue(response.headers().firstValue("Content-Type").orElseThrow().startsWith("application/json"));
        var json = mapper.readTree(response.body());
        assertEquals(4, json.size());
        assertEquals(status, json.get("status").asInt());
        assertEquals(path, json.get("path").asString());
        assertFalse(response.body().contains(PASSWORD));
        assertFalse(response.body().contains("password_hash"));
        assertFalse(response.body().contains("Exception"));
    }

    private JsonNode register(SessionClient client, String email, String extras) throws Exception {
        var response = client.call("POST", "/api/donors", registration(email, extras));
        assertEquals(201, response.statusCode(), response.body());
        var donor = mapper.readTree(response.body());
        accounts.add(donor.get("userId").asLong());
        assertFalse(donor.has("password"));
        assertFalse(donor.has("passwordHash"));
        return donor;
    }

    private String registration(String email, String extras) {
        return """
                {"email":"%s","password":"%s","bloodGroup":"A+","cityId":%d,
                 "weightKg":70,"dateOfBirth":"2000-01-01","available":true%s}
                """.formatted(email, PASSWORD, cityId(), extras);
    }

    private String update() {
        return """
                {"bloodGroup":"O-","cityId":%d,"weightKg":75,
                 "dateOfBirth":"2000-01-01","available":false}
                """.formatted(cityId());
    }

    private long cityId() {
        return jdbc.queryForObject("SELECT MIN(id) FROM cities", Long.class);
    }

    private long account(String role, boolean active) {
        String email = email();
        jdbc.update("INSERT INTO users(email,password_hash,user_role,active) VALUES(?,?,?,?)",
                email, encoder.encode(PASSWORD), role, active);
        long id = jdbc.queryForObject("SELECT id FROM users WHERE email=?", Long.class, email);
        accounts.add(id);
        return id;
    }

    private String emailFor(long id) {
        return jdbc.queryForObject("SELECT email FROM users WHERE id=?", String.class, id);
    }

    private String email() {
        return UUID.randomUUID() + "@example.test";
    }

    private HttpResponse<String> getWithSession(String path, String session) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Cookie", "JSESSIONID=" + session).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    // No production placeholder workflows: these endpoints only prove the filter rules.
    @RestController
    static class ProtectedRoutes {
        final AtomicInteger calls = new AtomicInteger();

        @GetMapping({"/api/admin/probe", "/admin/probe", "/donor/probe", "/hospital/probe"})
        String page() {
            return "Allowed";
        }

        @PostMapping({"/api/requests/{id}/cancel", "/api/requests/{id}/close"})
        @ResponseStatus(HttpStatus.NO_CONTENT)
        void operation() {
            calls.incrementAndGet();
        }
    }
}
