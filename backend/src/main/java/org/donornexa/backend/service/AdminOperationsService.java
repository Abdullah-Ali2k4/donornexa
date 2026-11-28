package org.donornexa.backend.service;

import org.donornexa.backend.dto.AdminOperationDtos.AdminSettingsResponse;
import org.donornexa.backend.dto.AdminOperationDtos.CityMutationRequest;
import org.donornexa.backend.dto.AdminOperationDtos.HospitalVerificationResponse;
import org.donornexa.backend.dto.AdminOperationDtos.UserBlockStatusResponse;
import org.donornexa.backend.dto.CityResponse;
import org.donornexa.backend.exception.BusinessRuleException;
import org.donornexa.backend.exception.ResourceNotFoundException;
import org.donornexa.backend.repository.AdminOperationsRepository;
import org.donornexa.backend.repository.AdminOperationsRepository.HospitalRecord;
import org.donornexa.backend.repository.AdminOperationsRepository.MatchState;
import org.donornexa.backend.repository.AdminOperationsRepository.UserRecord;
import org.donornexa.backend.repository.SystemSettingRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;

@Service
public class AdminOperationsService {
    private static final String ENTITY_HOSPITAL = "HOSPITAL";
    private static final String ENTITY_USER = "USER";
    private static final String ENTITY_REQUEST_MATCH = "REQUEST_MATCH";
    private static final String ENTITY_BLOOD_REQUEST = "BLOOD_REQUEST";
    private static final String ENTITY_CITY = "CITY";
    private static final String ENTITY_SYSTEM_SETTING = "SYSTEM_SETTING";
    private static final long COOLDOWN_SETTING_AUDIT_ID = 1L;

    private static final String ROLE_ADMIN = "ADMIN";
    private static final String ROLE_DONOR = "DONOR";
    private static final String ROLE_HOSPITAL = "HOSPITAL";

    private final AdminOperationsRepository repository;
    private final SystemSettingRepository settingRepository;
    private final DonorEligibilityService eligibilityService;
    private final AuditService auditService;
    private final Clock clock;

    public AdminOperationsService(
            AdminOperationsRepository repository,
            SystemSettingRepository settingRepository,
            DonorEligibilityService eligibilityService,
            AuditService auditService,
            Clock clock) {
        this.repository = repository;
        this.settingRepository = settingRepository;
        this.eligibilityService = eligibilityService;
        this.auditService = auditService;
        this.clock = clock;
    }

    @Transactional
    public HospitalVerificationResponse verifyHospital(long hospitalId, long adminUserId, String ipAddress) {
        HospitalRecord hospital = repository.lockHospitalById(hospitalId)
                .orElseThrow(() -> new ResourceNotFoundException("Hospital not found: " + hospitalId));
        OffsetDateTime now = OffsetDateTime.now(clock);

        repository.updateHospitalVerification(hospitalId, "VERIFIED", null, now);
        auditService.record(ENTITY_HOSPITAL, hospitalId, "VERIFY",
                hospital.verificationStatus(), "VERIFIED", adminUserId, ipAddress);
        return new HospitalVerificationResponse(hospitalId, "VERIFIED", null);
    }

    @Transactional
    public HospitalVerificationResponse rejectHospital(
            long hospitalId, String rawReason, long adminUserId, String ipAddress) {
        HospitalRecord hospital = repository.lockHospitalById(hospitalId)
                .orElseThrow(() -> new ResourceNotFoundException("Hospital not found: " + hospitalId));
        String reason = rawReason.trim();
        OffsetDateTime now = OffsetDateTime.now(clock);

        repository.updateHospitalVerification(hospitalId, "REJECTED", reason, now);
        auditService.record(ENTITY_HOSPITAL, hospitalId, "REJECT",
                hospital.verificationStatus(), "REJECTED", adminUserId, ipAddress);
        return new HospitalVerificationResponse(hospitalId, "REJECTED", reason);
    }

    @Transactional
    public UserBlockStatusResponse blockUser(long userId, long adminUserId, String ipAddress) {
        UserRecord user = repository.lockUser(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + userId));
        if (ROLE_ADMIN.equals(user.role())) {
            throw new BusinessRuleException("Admin accounts cannot be blocked");
        }
        if (!user.active()) {
            throw new BusinessRuleException("User account is already blocked");
        }

        int withdrawnMatches = 0;
        int cancelledRequests = 0;

        if (ROLE_DONOR.equals(user.role())) {
            withdrawnMatches = withdrawActiveOffersForBlockedDonor(userId, adminUserId, ipAddress);
        } else if (ROLE_HOSPITAL.equals(user.role())) {
            HospitalBlockOutcome outcome = cancelOpenRequestsForBlockedHospital(userId, adminUserId, ipAddress);
            withdrawnMatches = outcome.withdrawnMatches();
            cancelledRequests = outcome.cancelledRequests();
        }

        repository.updateUserActive(userId, false);
        auditService.record(ENTITY_USER, userId, "BLOCK", "ACTIVE", "BLOCKED", adminUserId, ipAddress);

        return new UserBlockStatusResponse(userId, user.role(), false, withdrawnMatches, cancelledRequests);
    }

    @Transactional
    public UserBlockStatusResponse unblockUser(long userId, long adminUserId, String ipAddress) {
        UserRecord user = repository.lockUser(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + userId));
        if (user.active()) {
            throw new BusinessRuleException("User account is already active");
        }

        repository.updateUserActive(userId, true);
        auditService.record(ENTITY_USER, userId, "UNBLOCK", "BLOCKED", "ACTIVE", adminUserId, ipAddress);
        return new UserBlockStatusResponse(userId, user.role(), true, 0, 0);
    }

    @Transactional(readOnly = true)
    public List<CityResponse> listCities() {
        return repository.findAllCities();
    }

    @Transactional
    public CityResponse createCity(CityMutationRequest request, long adminUserId, String ipAddress) {
        String name = request.name().trim();
        String province = normalizeOptional(request.province());
        if (repository.cityNameExists(name, null)) {
            throw new BusinessRuleException("City already exists: " + name);
        }

        long id = repository.insertCity(name, province);
        auditService.record(ENTITY_CITY, id, "CREATE", null, name, adminUserId, ipAddress);
        return new CityResponse(id, name, province);
    }

    @Transactional
    public CityResponse updateCity(long cityId, CityMutationRequest request, long adminUserId, String ipAddress) {
        CityResponse existing = repository.findCityById(cityId)
                .orElseThrow(() -> new ResourceNotFoundException("City not found: " + cityId));
        String name = request.name().trim();
        String province = normalizeOptional(request.province());
        if (repository.cityNameExists(name, cityId)) {
            throw new BusinessRuleException("City already exists: " + name);
        }

        repository.updateCity(cityId, name, province);
        auditService.record(ENTITY_CITY, cityId, "UPDATE", existing.name(), name, adminUserId, ipAddress);
        return new CityResponse(cityId, name, province);
    }

    @Transactional
    public void deleteCity(long cityId, long adminUserId, String ipAddress) {
        CityResponse existing = repository.findCityById(cityId)
                .orElseThrow(() -> new ResourceNotFoundException("City not found: " + cityId));
        if (repository.isCityInUse(cityId)) {
            throw new BusinessRuleException("Cannot delete city that is referenced by donors or hospitals");
        }
        try {
            repository.deleteCity(cityId);
        } catch (DataIntegrityViolationException exception) {
            throw new BusinessRuleException("Cannot delete city that is referenced by donors or hospitals");
        }
        auditService.record(ENTITY_CITY, cityId, "DELETE", existing.name(), null, adminUserId, ipAddress);
    }

    @Transactional(readOnly = true)
    public AdminSettingsResponse getSettings() {
        return new AdminSettingsResponse(eligibilityService.getEffectiveCooldownDays());
    }

    @Transactional
    public AdminSettingsResponse updateSettings(int cooldownDays, long adminUserId, String ipAddress) {
        int previous = eligibilityService.getEffectiveCooldownDays();
        OffsetDateTime now = OffsetDateTime.now(clock);
        settingRepository.upsertSetting(
                SystemSettingRepository.KEY_COOLDOWN_DAYS,
                String.valueOf(cooldownDays),
                adminUserId,
                now);
        auditService.record(ENTITY_SYSTEM_SETTING, COOLDOWN_SETTING_AUDIT_ID, "UPDATE_COOLDOWN_DAYS",
                String.valueOf(previous), String.valueOf(cooldownDays), adminUserId, ipAddress);
        return new AdminSettingsResponse(cooldownDays);
    }

    private int withdrawActiveOffersForBlockedDonor(long userId, long adminUserId, String ipAddress) {
        Long donorId = repository.findDonorIdByUserId(userId).orElse(null);
        if (donorId == null) {
            return 0;
        }
        // Lock distinct requests in ascending ID order so concurrent admin blocks cannot deadlock.
        List<Long> requestIds = repository.findDistinctActiveMatchRequestIdsForDonor(donorId);
        int withdrawn = 0;
        for (Long requestId : requestIds) {
            repository.lockRequestRow(requestId);
            List<MatchState> matches = repository.findActiveMatchesForRequestAndDonor(requestId, donorId);
            for (MatchState match : matches) {
                if ("ACCEPTED".equals(match.status()) && repository.hasDonationForMatch(match.id())) {
                    continue;
                }
                if (repository.markMatchWithdrawn(match.id(), match.status()) == 1) {
                    auditService.record(ENTITY_REQUEST_MATCH, match.id(), "WITHDRAW",
                            match.status(), "WITHDRAWN", adminUserId, ipAddress);
                    withdrawn++;
                }
            }
        }
        return withdrawn;
    }

    private HospitalBlockOutcome cancelOpenRequestsForBlockedHospital(
            long userId, long adminUserId, String ipAddress) {
        HospitalRecord hospital = repository.lockHospitalByUserId(userId).orElse(null);
        if (hospital == null) {
            return new HospitalBlockOutcome(0, 0);
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        List<Long> requestIds = repository.findOpenRequestIdsForHospital(hospital.id());
        int cancelled = 0;
        int withdrawn = 0;

        // Admin suspension cancels open requests without applying the #8 self-cancellation trust penalty.
        for (Long requestId : requestIds) {
            repository.lockRequestRow(requestId);
            if (repository.cancelOpenRequest(requestId, now) == 1) {
                auditService.record(ENTITY_BLOOD_REQUEST, requestId, "ADMIN_BLOCK_CANCEL",
                        "OPEN", "CANCELLED", adminUserId, ipAddress);
                cancelled++;
            }
            for (MatchState match : repository.findActiveMatchesForRequest(requestId)) {
                if ("ACCEPTED".equals(match.status()) && repository.hasDonationForMatch(match.id())) {
                    continue;
                }
                if (repository.markMatchWithdrawn(match.id(), match.status()) == 1) {
                    auditService.record(ENTITY_REQUEST_MATCH, match.id(), "WITHDRAW",
                            match.status(), "WITHDRAWN", adminUserId, ipAddress);
                    withdrawn++;
                }
            }
        }
        return new HospitalBlockOutcome(cancelled, withdrawn);
    }

    private static String normalizeOptional(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return raw.trim();
    }

    private record HospitalBlockOutcome(int cancelledRequests, int withdrawnMatches) {
    }
}
