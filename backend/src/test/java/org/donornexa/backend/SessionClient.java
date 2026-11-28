package org.donornexa.backend;

import tools.jackson.databind.json.JsonMapper;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Real cookies and server-issued CSRF tokens; no mocked authentication. */
class SessionClient {
    private final int port;
    private final CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
    private final HttpClient client = HttpClient.newBuilder().cookieHandler(cookies).build();
    private String csrfToken;
    private String csrfHeader = "X-CSRF-TOKEN";

    SessionClient(int port) {
        this.port = port;
    }

    HttpResponse<String> refreshCsrf() throws Exception {
        var response = raw("GET", "/api/csrf", null, "application/json", null);
        assertEquals(200, response.statusCode(), response.body());
        var json = JsonMapper.builder().build().readTree(response.body());
        csrfToken = json.get("token").asString();
        csrfHeader = json.get("headerName").asString();
        return response;
    }

    HttpResponse<String> call(String method, String path, String body) throws Exception {
        if (!method.equals("GET") && csrfToken == null) {
            refreshCsrf();
        }
        return raw(method, path, body, "application/json", method.equals("GET") ? null : csrfToken);
    }

    HttpResponse<String> loginAttempt(String email, String password) throws Exception {
        refreshCsrf();
        return raw("POST", "/api/login", "email=" + URLEncoder.encode(email, StandardCharsets.UTF_8)
                + "&password=" + URLEncoder.encode(password, StandardCharsets.UTF_8),
                "application/x-www-form-urlencoded", csrfToken);
    }

    void login(String email, String password) throws Exception {
        var response = loginAttempt(email, password);
        assertEquals(204, response.statusCode(), response.body());
        refreshCsrf();
    }

    HttpResponse<String> raw(String method, String path, String body, String contentType, String token) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", contentType)
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body));
        if (token != null) {
            builder.header(csrfHeader, token);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    String token() {
        return csrfToken;
    }

    String sessionId() {
        return cookies.getCookieStore().getCookies().stream()
                .filter(cookie -> cookie.getName().equals("JSESSIONID")).findFirst().orElseThrow().getValue();
    }
}
