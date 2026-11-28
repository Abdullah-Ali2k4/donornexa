package org.donornexa.backend.service;

import org.donornexa.backend.dto.MatchSummaryResponse;
import org.donornexa.backend.dto.RevealedContactResponse;
import org.donornexa.backend.exception.BusinessRuleException;
import org.donornexa.backend.exception.ResourceNotFoundException;
import org.donornexa.backend.repository.ContactRevealRepository;
import org.donornexa.backend.repository.ContactRevealRepository.HospitalContext;
import org.donornexa.backend.repository.ContactRevealRepository.MatchedDonorRow;
import org.donornexa.backend.repository.ContactRevealRepository.RevealTarget;
import org.donornexa.backend.validation.InputPatterns;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class ContactRevealService {
    private static final String ENTITY_REQUEST_MATCH = "REQUEST_MATCH";
    private static final String ACTION_REVEAL = "REVEAL";
    private static final String STATUS_VERIFIED = "VERIFIED";
    private static final String STATUS_ACCEPTED = "ACCEPTED";
    private static final String STATUS_COMPLETED = "COMPLETED";

    private final ContactRevealRepository repository;
    private final AuditService auditService;

    public ContactRevealService(ContactRevealRepository repository, AuditService auditService) {
        this.repository = repository;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public List<MatchSummaryResponse> listMatches(long requestId, long actorUserId) {
        HospitalContext hospital = requireVerifiedHospital(actorUserId);
        long ownerHospitalId = repository.findRequestHospitalId(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("Blood request not found: " + requestId));
        if (ownerHospitalId != hospital.id()) {
            throw new AccessDeniedException("Cannot view matches for another hospital's request");
        }
        return repository.findMatchesForRequest(requestId).stream()
                .map(this::toSummaryResponse)
                .toList();
    }

    @Transactional
    public RevealedContactResponse revealDonorContact(long requestId, long matchId, long actorUserId, String ipAddress) {
        HospitalContext hospital = requireVerifiedHospital(actorUserId);
        long ownerHospitalId = repository.findRequestHospitalId(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("Blood request not found: " + requestId));
        if (ownerHospitalId != hospital.id()) {
            throw new AccessDeniedException("Cannot reveal contacts for another hospital's request");
        }

        RevealTarget target = repository.findRevealTarget(requestId, matchId)
                .orElseThrow(() -> new BusinessRuleException("Match does not belong to this blood request"));

        if (!STATUS_ACCEPTED.equals(target.status()) && !STATUS_COMPLETED.equals(target.status())) {
            throw new BusinessRuleException("Donor contact details can only be revealed after acceptance");
        }
        if (!target.donorActive()) {
            throw new BusinessRuleException("Donor contact details cannot be revealed for a blocked account");
        }

        // Fail closed: audit write executes in this transaction with zero contact data in audit_logs.
        auditService.record(ENTITY_REQUEST_MATCH, target.matchId(), ACTION_REVEAL,
                target.status(), target.status(), actorUserId, ipAddress);

        return new RevealedContactResponse(
                target.matchId(),
                target.requestId(),
                target.donorId(),
                target.name(),
                InputPatterns.formatMobile(target.rawPhone()),
                target.email(),
                target.bloodGroup(),
                target.cityName());
    }

    private HospitalContext requireVerifiedHospital(long actorUserId) {
        HospitalContext hospital = repository.findHospitalByUserId(actorUserId)
                .orElseThrow(() -> new AccessDeniedException("Hospital account is required"));
        if (!STATUS_VERIFIED.equals(hospital.verificationStatus())) {
            throw new AccessDeniedException("Verified hospital account is required");
        }
        return hospital;
    }

    private MatchSummaryResponse toSummaryResponse(MatchedDonorRow row) {
        return new MatchSummaryResponse(
                row.matchId(),
                row.requestId(),
                row.donorId(),
                row.bloodGroup(),
                row.cityName(),
                maskPhone(row.rawPhone()),
                row.score(),
                row.status(),
                row.respondedAt(),
                row.declineReason());
    }

    static String maskPhone(String rawPhone) {
        if (rawPhone == null || rawPhone.isBlank()) {
            return null;
        }
        String digits = rawPhone.replaceAll("[^0-9]", "");
        if (digits.length() >= 4) {
            return digits.substring(0, 2) + "**-*******";
        }
        return "****";
    }
}
