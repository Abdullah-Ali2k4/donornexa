package org.donornexa.backend;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.assertEquals;

@ActiveProfiles("dev")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:local-console-tests;DB_CLOSE_DELAY=-1")
class LocalH2SecurityTest {
    @LocalServerPort
    private int port;
    @Autowired
    private Environment environment;

    @Test
    void consoleExceptionIsConfinedToLoopbackDevAndDoesNotDisableApiCsrf() throws Exception {
        assertEquals("127.0.0.1", environment.getProperty("server.address"));
        assertEquals("true", environment.getProperty("spring.h2.console.enabled"));
        var client = new SessionClient(port);
        var console = client.call("GET", "/h2-console/", null);
        assertEquals(200, console.statusCode());
        assertEquals("SAMEORIGIN", console.headers().firstValue("X-Frame-Options").orElseThrow());
        assertEquals(403, client.raw("POST", "/api/donors", "{}", "application/json", null).statusCode());
        var protectedApi = client.call("GET", "/api/me", null);
        assertEquals(401, protectedApi.statusCode());
        assertEquals("DENY", protectedApi.headers().firstValue("X-Frame-Options").orElseThrow());
    }
}
