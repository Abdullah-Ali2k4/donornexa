package org.donornexa.backend;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ActiveProfiles({"https", "dev"})
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:https-cookie-tests;DB_CLOSE_DELAY=-1")
class HttpsSessionCookieTest {
    @LocalServerPort
    private int port;
    @Autowired
    private Environment environment;

    @Test
    void httpsCookiesAreSecureAndConsoleStaysDisabledEvenWithDevActive() throws Exception {
        var response = new SessionClient(port).refreshCsrf();
        String cookie = response.headers().firstValue("Set-Cookie").orElseThrow();
        assertTrue(cookie.contains("Secure"));
        assertTrue(cookie.contains("HttpOnly"));
        assertTrue(cookie.contains("SameSite=Lax"));
        assertEquals("false", environment.getProperty("spring.h2.console.enabled"));
        assertEquals(401, new SessionClient(port).call("GET", "/h2-console/", null).statusCode());
    }
}
