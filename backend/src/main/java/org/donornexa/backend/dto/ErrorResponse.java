package org.donornexa.backend.dto;

public record ErrorResponse(int status, String error, String message, String path) {
}
