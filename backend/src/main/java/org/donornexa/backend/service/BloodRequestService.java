package org.donornexa.backend.service;

import org.donornexa.backend.dto.BloodRequestResponse;
import org.donornexa.backend.dto.CreateBloodRequestRequest;
import org.donornexa.backend.entity.Urgency;
import org.donornexa.backend.exception.BusinessRuleException;
import org.donornexa.backend.exception.ResourceNotFoundException;
import org.donornexa.backend.repository.BloodRequestRepository;
import org.donornexa.backend.repository.BloodRequestRepository.BloodRequestRow;
import org.donornexa.backend.repository.BloodRequestRepository.HospitalRow;
import org.donornexa.backend.repository.MatchingRepository.MatchScore;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

@Service
public class BloodRequestService {
    public static final int MAX_OPEN_CRITICAL_REQUESTS = 3;

    private static final String ENTITY_BLOOD_REQUEST = "BLOOD_REQUEST";
    private static final String STATUS_OPEN = "OPEN";
    private static final String STATUS_VERIFIED = "VERIFIED";

    private final BloodRequestRepository repository;
    private final AuditService auditService;
    private final MatchingService matchingService;
    private final Clock clock;

    public BloodRequestService(BloodRequestRepository repository, AuditService auditService,
                               MatchingService matchingService, Clock clock) {
        this.repository = repository;
        this.auditService = auditService;
        this.matchingService = matchingService;
        this.clock = clock;
    }

    @Transactional
    public BloodRequestResponse create(CreateBloodRequestRequest request, long actorUserId, String ipAddress) {
        Instant nowInstant = clock.instant();
        if (!request.requiredBy().toInstant().isAfter(nowInstant)) {
            throw new BusinessRuleException("requiredBy must be in the future");
        }

        // Lock the hospital row before checking the CRITICAL cap to serialize concurrent creates.
        HospitalRow hospital = repository.lockHospitalByUserId(actorUserId)
                .orElseThrow(() -> new AccessDeniedException("Hospital account is required"));
        if (!STATUS_VERIFIED.equals(hospital.verificationStatus())) {
            throw new AccessDeniedException("Only verified hospitals can create blood requests");
        }

        if (request.urgency() == Urgency.CRITICAL) {
            int openCritical = repository.countOpenCriticalRequests(hospital.id());
            if (openCritical >= MAX_OPEN_CRITICAL_REQUESTS) {
                throw new BusinessRuleException(
                        "Hospital already has the maximum of 3 open CRITICAL blood requests");
            }
        }

        OffsetDateTime now = OffsetDateTime.ofInstant(nowInstant, clock.getZone());
        OffsetDateTime requiredBy = OffsetDateTime.ofInstant(request.requiredBy().toInstant(), clock.getZone());
        String ward = normalizeOptionalText(request.ward());
        String notes = normalizeOptionalText(request.notes());

        long requestId = repository.insertOpenRequest(
                hospital.id(), request.bloodGroup(), request.unitsNeeded(),
                request.urgency(), requiredBy, ward, notes, now);

        auditService.record(ENTITY_BLOOD_REQUEST, requestId, "CREATE", null, STATUS_OPEN, actorUserId, ipAddress);
        List<MatchScore> matches = matchingService.matchAndNotify(requestId, actorUserId, ipAddress);

        return new BloodRequestResponse(
                requestId,
                hospital.id(),
                hospital.name(),
                request.bloodGroup(),
                request.unitsNeeded(),
                0,
                request.urgency(),
                STATUS_OPEN,
                requiredBy,
                ward,
                notes,
                now,
                matches.size());
    }

    @Transactional(readOnly = true)
    public List<BloodRequestResponse> listForHospital(long actorUserId) {
        HospitalRow hospital = requireVerifiedHospital(actorUserId);
        return repository.findByHospitalId(hospital.id()).stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public BloodRequestResponse getForHospital(long requestId, long actorUserId) {
        HospitalRow hospital = requireVerifiedHospital(actorUserId);
        BloodRequestRow row = repository.findByIdAndHospitalId(requestId, hospital.id())
                .orElseThrow(() -> new ResourceNotFoundException("Blood request not found: " + requestId));
        return toResponse(row);
    }

    private HospitalRow requireVerifiedHospital(long actorUserId) {
        HospitalRow hospital = repository.findHospitalByUserId(actorUserId)
                .orElseThrow(() -> new AccessDeniedException("Hospital account is required"));
        if (!STATUS_VERIFIED.equals(hospital.verificationStatus())) {
            throw new AccessDeniedException("Only verified hospitals can access blood requests");
        }
        return hospital;
    }

    private BloodRequestResponse toResponse(BloodRequestRow row) {
        return new BloodRequestResponse(
                row.id(),
                row.hospitalId(),
                row.hospitalName(),
                row.bloodGroup(),
                row.unitsNeeded(),
                row.unitsFulfilled(),
                row.urgency(),
                row.status(),
                row.requiredBy(),
                row.ward(),
                row.notes(),
                row.createdAt(),
                row.matchedDonorCount());
    }

    private String normalizeOptionalText(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
