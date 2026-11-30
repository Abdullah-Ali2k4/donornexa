package org.donornexa.backend.controller;

import org.donornexa.backend.exception.ResourceNotFoundException;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;

@RestController
public class PageController {
    private static final MediaType TEXT_HTML_UTF8 = new MediaType("text", "html", StandardCharsets.UTF_8);

    @GetMapping("/")
    public ResponseEntity<Resource> home() {
        return serveStatic("static/index.html");
    }

    @GetMapping("/login")
    public ResponseEntity<Resource> login() {
        return serveStatic("static/login.html");
    }

    @GetMapping("/register")
    public ResponseEntity<Resource> register() {
        return serveStatic("static/register.html");
    }

    @GetMapping({"/donor", "/donor/"})
    public ResponseEntity<Resource> donorDashboard() {
        return serveStatic("static/donor/index.html");
    }

    @GetMapping({"/hospital", "/hospital/"})
    public ResponseEntity<Resource> hospitalDashboard() {
        return serveStatic("static/hospital/index.html");
    }

    @GetMapping({"/admin", "/admin/"})
    public ResponseEntity<Resource> adminDashboard() {
        return serveStatic("static/admin/index.html");
    }

    private ResponseEntity<Resource> serveStatic(String classpathLocation) {
        Resource resource = new ClassPathResource(classpathLocation);
        if (!resource.exists()) {
            throw new ResourceNotFoundException("Page not found");
        }
        return ResponseEntity.ok()
                .contentType(TEXT_HTML_UTF8)
                .cacheControl(CacheControl.noCache())
                .body(resource);
    }
}
