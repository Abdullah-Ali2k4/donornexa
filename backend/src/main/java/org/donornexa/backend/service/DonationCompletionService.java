package org.donornexa.backend.service;

import org.donornexa.backend.dto.DonationCompletionResponse;
import org.donornexa.backend.exception.BusinessRuleException;
import org.donornexa.backend.exception.ResourceNotFoundException;
import org.donornexa.backend.repository.DonationCompletionRepository;
import org.donornexa.backend.repository.DonationCompletionRepository.HospitalRow;
import org.donornexa.backend.repository.DonationCompletionRepository.LockedRequest;
import org.donornexa.backend.repository.DonationCompletionRepository.MatchRow;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Optional;

@Service
public class DonationCompletionService {
    private static final String STATUS_VERIFIED = "VERIFIED";
    private static final String STATUS_OPEN = "OPEN";
    private static final String STATUS_FULFILLED = "FULFILLED";
    private static final String STATUS_ACCEPTED = "ACCEPTED";
    private static final String STATUS_COMPLETED = "COMPLETED";

    private final DonationCompletionRepository repository;
    private final AuditService auditService;
    private final Clock clock;

    public DonationCompletionService(DonationCompletionRepository repository,
                                     AuditService auditService, Clock clock) {
        this.repository = repository;
        this.auditService = auditService;
        this.clock = clock;
    }

    @Transactional
    public DonationCompletionResponse complete(
            long requestId, long matchId, Integer requestedUnits, long actorUserId, String ipAddress) {
        int units = requestedUnits == null ? 1 : requestedUnits;
        if (units < 1) {
            throw new BusinessRuleException("Donation units must be at least 1");
        }

        // Global lock order: hospitals -> blood_requests -> blood_inventory / request_matches.
        HospitalRow hospital = repository.lockHospitalByUserId(actorUserId)
                .orElseThrow(() -> new AccessDeniedException("Hospital account is required"));
        if (!STATUS_VERIFIED.equals(hospital.verificationStatus())) {
            throw new AccessDeniedException("Only verified hospitals can complete donations");
        }

        LockedRequest request = repository.lockRequest(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("Blood request not found: " + requestId));
        if (request.hospitalId() != hospital.id()) {
            throw new AccessDeniedException("Cannot complete a donation for another hospital's request");
        }
        if (!STATUS_OPEN.equals(request.status())) {
            throw new BusinessRuleException("Only open blood requests can record completed donations");
        }

        MatchRow match = repository.findMatchForRequest(matchId, requestId)
                .orElseThrow(() -> new BusinessRuleException("Match does not belong to this blood request"));
        if (!STATUS_ACCEPTED.equals(match.status())) {
            throw new BusinessRuleException("Only accepted matches can be marked completed");
        }

        int completedBefore = repository.sumCompletedDonationUnits(requestId);
        int remaining = request.unitsNeeded() - completedBefore;
        if (units > remaining) {
            throw new BusinessRuleException("Donation units exceed remaining requested units");
        }

        if (repository.markMatchCompleted(matchId) != 1) {
            throw new BusinessRuleException("Match has already been completed");
        }

        Instant nowInstant = clock.instant();
        LocalDate donatedOn = LocalDate.ofInstant(nowInstant, clock.getZone());
        OffsetDateTime now = OffsetDateTime.ofInstant(nowInstant, clock.getZone());

        // Inserting into donations fires DonationCompletionTrigger (updates donors.last_donation_date).
        long donationId = repository.insertDonation(matchId, units, donatedOn, actorUserId);

        Optional<Integer> existingInventory = repository.lockInventoryUnits(hospital.id(), request.bloodGroup());
        int inventoryBefore = existingInventory.orElse(0);
        int inventoryAfter = inventoryBefore + units;
        if (existingInventory.isPresent()) {
            repository.updateInventory(hospital.id(), request.bloodGroup(), inventoryAfter, now);
        } else {
            repository.insertInventory(hospital.id(), request.bloodGroup(), inventoryAfter, now);
        }

        int newFulfilled = completedBefore + units;
        String nextStatus = newFulfilled >= request.unitsNeeded() ? STATUS_FULFILLED : STATUS_OPEN;
        repository.updateRequestProgress(requestId, newFulfilled, nextStatus, now);

        auditService.record("DONATION", donationId, "CREATE", null, String.valueOf(units), actorUserId, ipAddress);
        auditService.record("REQUEST_MATCH", matchId, "COMPLETE", STATUS_ACCEPTED, STATUS_COMPLETED, actorUserId, ipAddress);
        auditService.record("BLOOD_INVENTORY", hospital.id(), "CREDIT",
                String.valueOf(inventoryBefore), String.valueOf(inventoryAfter), actorUserId, ipAddress);
        if (STATUS_FULFILLED.equals(nextStatus)) {
            auditService.record("BLOOD_REQUEST", requestId, "FULFILL",
                    STATUS_OPEN, STATUS_FULFILLED, actorUserId, ipAddress);
        }

        return new DonationCompletionResponse(
                donationId,
                matchId,
                requestId,
                match.donorId(),
                units,
                donatedOn,
                request.bloodGroup(),
                newFulfilled,
                request.unitsNeeded(),
                nextStatus,
                inventoryAfter);
    }
}
