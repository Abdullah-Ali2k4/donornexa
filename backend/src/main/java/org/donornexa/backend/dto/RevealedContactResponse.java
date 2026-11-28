package org.donornexa.backend.dto;

/**
 * Post-accept donor contact details returned only after an audited REVEAL event.
 */
public record RevealedContactResponse(
        long matchId,
        long requestId,
        long donorId,
        String name,
        String phone,
        String email,
        String bloodGroup,
        String city) {
}
