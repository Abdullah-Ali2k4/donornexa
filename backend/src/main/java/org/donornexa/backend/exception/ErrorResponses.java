package org.donornexa.backend.exception;

import jakarta.servlet.http.HttpServletRequest;
import org.donornexa.backend.dto.ErrorResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

public final class ErrorResponses {

    private ErrorResponses() {
    }

    public static ResponseEntity<?> respond(HttpStatus status, String apiMessage, HttpServletRequest request) {
        return respond(status, apiMessage, request, request.getRequestURI());
    }

    public static ResponseEntity<?> respond(
            HttpStatus status, String apiMessage, HttpServletRequest request, String path) {
        if (isApiRequest(request, path)) {
            ErrorResponse body = new ErrorResponse(
                    status.value(), status.getReasonPhrase(), apiMessage, path);
            return ResponseEntity.status(status)
                    .cacheControl(CacheControl.noStore())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body);
        }
        return ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType("text/html;charset=UTF-8"))
                .body(staticHtmlPage(status));
    }

    private static boolean isApiRequest(HttpServletRequest request, String path) {
        String servletPath = request.getServletPath();
        if (servletPath != null && servletPath.startsWith("/api/")) {
            return true;
        }
        return path != null && path.startsWith("/api/");
    }

    // Static content only: never interpolate untrusted URLs, inputs, or stack traces.
    private static String staticHtmlPage(HttpStatus status) {
        return switch (status) {
            case NOT_FOUND -> """
                    <!doctype html><html lang="en"><head><meta charset="utf-8"><title>Page not found</title></head><body><h1>404 — Page not found</h1><p>The requested page could not be found.</p><a href="/">Back to home</a></body></html>""";
            case METHOD_NOT_ALLOWED -> """
                    <!doctype html><html lang="en"><head><meta charset="utf-8"><title>Method not allowed</title></head><body><h1>405 — Method not allowed</h1><p>That action is not supported for this page.</p><a href="/">Back to home</a></body></html>""";
            case BAD_REQUEST, CONFLICT -> """
                    <!doctype html><html lang="en"><head><meta charset="utf-8"><title>Request rejected</title></head><body><h1>%d — %s</h1><p>Your request could not be processed.</p><a href="/">Back to home</a></body></html>"""
                    .formatted(status.value(), status.getReasonPhrase());
            default -> """
                    <!doctype html><html lang="en"><head><meta charset="utf-8"><title>Unexpected error</title></head><body><h1>500 — Unexpected error</h1><p>Something went wrong on our side. Please try again later.</p><a href="/">Back to home</a></body></html>""";
        };
    }
}
