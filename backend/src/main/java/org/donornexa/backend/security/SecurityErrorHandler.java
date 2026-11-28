package org.donornexa.backend.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.donornexa.backend.dto.ErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;

@Component
public class SecurityErrorHandler implements AuthenticationEntryPoint, AccessDeniedHandler {
    private final ObjectMapper mapper;

    public SecurityErrorHandler(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException exception)
            throws IOException {
        respond(request, response, HttpStatus.UNAUTHORIZED, "Authentication is required");
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException exception)
            throws IOException {
        respond(request, response, HttpStatus.FORBIDDEN, "Access denied");
    }

    public void respond(HttpServletRequest request, HttpServletResponse response, HttpStatus status, String message)
            throws IOException {
        response.setStatus(status.value());
        response.setHeader("Cache-Control", "no-store");
        if (request.getServletPath().startsWith("/api/")) {
            response.setContentType("application/json");
            mapper.writeValue(response.getOutputStream(), new ErrorResponse(
                    status.value(), status.getReasonPhrase(), message, request.getRequestURI()));
        } else {
            response.setContentType("text/html;charset=UTF-8");
            // Static content only: do not interpolate untrusted URLs or error details.
            response.getWriter().write(status == HttpStatus.UNAUTHORIZED
                    ? "<!doctype html><html lang=\"en\"><title>Sign in required</title><h1>401 — Sign in required</h1><p>Sign in to access this page.</p><a href=\"/login\">Sign in</a></html>"
                    : "<!doctype html><html lang=\"en\"><title>Access denied</title><h1>403 — Access denied</h1><p>Your account cannot access this page.</p></html>");
        }
    }
}
