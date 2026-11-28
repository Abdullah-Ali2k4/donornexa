package org.donornexa.backend;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.rolling.RollingFileAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:error-handling-tests;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "spring.jpa.show-sql=false"
})
@Import(ErrorHandlingApiTest.FaultyTestRoutes.class)
class ErrorHandlingApiTest {
    private static final String PASSWORD = "StrongPass123";

    private final JsonMapper mapper = JsonMapper.builder().build();

    @LocalServerPort private int port;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PasswordEncoder encoder;

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM users");
    }

    @Test
    void renders404And500AsJsonForApiAndHtmlForBrowserAndLogsErrors() throws Exception {
        var anon = new SessionClient(port);
        assertEquals(401, anon.call("GET", "/unknown-protected-page", null).statusCode());

        var publicMissing = anon.call("GET", "/assets/does-not-exist.js", null);
        assertEquals(404, publicMissing.statusCode());
        assertTrue(publicMissing.headers().firstValue("Content-Type").orElseThrow().startsWith("text/html"));
        assertTrue(publicMissing.body().contains("404"));
        assertFalse(publicMissing.body().contains("Whitelabel"));

        String email = UUID.randomUUID() + "@example.test";
        jdbc.update("INSERT INTO users(email,password_hash,user_role,active) VALUES (?,?,?,TRUE)",
                email, encoder.encode(PASSWORD), "DONOR");
        var donor = new SessionClient(port);
        donor.login(email, PASSWORD);

        var browser404 = donor.call("GET", "/nonexistent-browser-route", null);
        assertEquals(404, browser404.statusCode());
        assertTrue(browser404.headers().firstValue("Content-Type").orElseThrow().startsWith("text/html"));
        assertTrue(browser404.body().contains("404"));

        var api404 = donor.call("GET", "/api/nonexistent-endpoint", null);
        assertEquals(404, api404.statusCode());
        assertTrue(api404.headers().firstValue("Content-Type").orElseThrow().startsWith("application/json"));
        JsonNode json404 = mapper.readTree(api404.body());
        assertEquals(4, json404.size());
        assertEquals(404, json404.get("status").asInt());
        assertEquals("/api/nonexistent-endpoint", json404.get("path").asString());

        String marker = "/api/test-boom?probe=" + UUID.randomUUID();
        var api500 = donor.call("GET", marker, null);
        assertEquals(500, api500.statusCode());
        assertTrue(api500.headers().firstValue("Content-Type").orElseThrow().startsWith("application/json"));
        assertFalse(api500.body().contains("internal db secret"));
        assertFalse(api500.body().contains("IllegalStateException"));

        var browser500 = donor.call("GET", "/test-boom", null);
        assertEquals(500, browser500.statusCode());
        assertTrue(browser500.headers().firstValue("Content-Type").orElseThrow().startsWith("text/html"));
        assertTrue(browser500.body().contains("500"));
        assertFalse(browser500.body().contains("internal db secret"));

        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        Logger root = context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        var appender = assertInstanceOf(RollingFileAppender.class, root.getAppender("ERROR_FILE"));
        @SuppressWarnings("unchecked")
        RollingFileAppender<ILoggingEvent> errorFileAppender = (RollingFileAppender<ILoggingEvent>) appender;
        assertNotNull(errorFileAppender.getFile());
        Path logPath = Path.of(errorFileAppender.getFile());
        assertTrue(Files.exists(logPath), "Expected error log file at " + logPath);
        String logContent = Files.readString(logPath);
        assertTrue(logContent.contains("Unhandled request error on GET /api/test-boom"));
        assertFalse(logContent.contains(" INFO "), "error.log must only capture WARN and above");
    }

    @RestController
    static class FaultyTestRoutes {
        @GetMapping({"/api/test-boom", "/test-boom"})
        String boom() {
            throw new IllegalStateException("internal db secret");
        }
    }
}
