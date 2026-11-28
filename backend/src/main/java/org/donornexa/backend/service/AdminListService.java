package org.donornexa.backend.service;

import jakarta.validation.ConstraintViolationException;
import org.donornexa.backend.dto.AdminListDtos.AuditLogListItem;
import org.donornexa.backend.dto.AdminListDtos.BloodRequestListItem;
import org.donornexa.backend.dto.AdminListDtos.DonationListItem;
import org.donornexa.backend.dto.AdminListDtos.DonorListItem;
import org.donornexa.backend.dto.AdminListDtos.HospitalListItem;
import org.donornexa.backend.dto.AdminListDtos.UserListItem;
import org.donornexa.backend.dto.PagedResponse;
import org.donornexa.backend.entity.BloodGroup;
import org.donornexa.backend.entity.Urgency;
import org.donornexa.backend.repository.AdminListRepository;
import org.donornexa.backend.repository.AdminListRepository.AuditLogSort;
import org.donornexa.backend.repository.AdminListRepository.DonationSort;
import org.donornexa.backend.repository.AdminListRepository.DonorSort;
import org.donornexa.backend.repository.AdminListRepository.HospitalSort;
import org.donornexa.backend.repository.AdminListRepository.QueryResult;
import org.donornexa.backend.repository.AdminListRepository.RequestSort;
import org.donornexa.backend.repository.AdminListRepository.SortDirection;
import org.donornexa.backend.repository.AdminListRepository.UserSort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
public class AdminListService {
    public static final int DEFAULT_PAGE = 0;
    public static final int DEFAULT_SIZE = 20;
    public static final int MAX_PAGE_SIZE = 100;

    private static final Set<String> VALID_ROLES = Set.of("DONOR", "HOSPITAL", "ADMIN");
    private static final Set<String> VALID_VERIFICATION_STATUSES = Set.of("PENDING", "VERIFIED", "REJECTED");
    private static final Set<String> VALID_REQUEST_STATUSES = Set.of("OPEN", "FULFILLED", "EXPIRED", "CLOSED", "CANCELLED");

    private final AdminListRepository repository;
    private final CsvExporter csvExporter;

    public AdminListService(AdminListRepository repository, CsvExporter csvExporter) {
        this.repository = repository;
        this.csvExporter = csvExporter;
    }

    @Transactional(readOnly = true)
    public PagedResponse<UserListItem> listUsers(
            String q, String role, Boolean active, LocalDate from, LocalDate to,
            String sort, String dir, int page, int size) {
        validatePagination(page, size);
        String normalizedRole = normalizeAllowlisted(role, VALID_ROLES, "role");
        UserSort sortEnum = UserSort.parse(sort);
        SortDirection dirEnum = SortDirection.parse(dir);

        QueryResult<UserListItem> result = repository.findUsers(
                q, normalizedRole, active, from, to, sortEnum, dirEnum, size, page * size);
        return toPagedResponse(result, page, size, sortEnum.key(), dirEnum.sql());
    }

    @Transactional(readOnly = true)
    public byte[] exportUsersCsv(
            String q, String role, Boolean active, LocalDate from, LocalDate to,
            String sort, String dir) {
        String normalizedRole = normalizeAllowlisted(role, VALID_ROLES, "role");
        UserSort sortEnum = UserSort.parse(sort);
        SortDirection dirEnum = SortDirection.parse(dir);
        List<UserListItem> rows = repository.findUsers(
                q, normalizedRole, active, from, to, sortEnum, dirEnum, AdminListRepository.EXPORT_MAX_ROWS, 0).items();

        return csvExporter.writeCsv(
                List.of("id", "email", "name", "role", "active", "created_at"),
                rows.stream()
                        .map(u -> List.<Object>of(
                                u.id(), u.email(), u.name() == null ? "" : u.name(),
                                u.role(), u.active(), u.createdAt()))
                        .toList());
    }

    @Transactional(readOnly = true)
    public PagedResponse<DonorListItem> listDonors(
            String q, String bloodGroup, Long cityId, Boolean available,
            String sort, String dir, int page, int size) {
        validatePagination(page, size);
        String normalizedGroup = normalizeBloodGroup(bloodGroup);
        DonorSort sortEnum = DonorSort.parse(sort);
        SortDirection dirEnum = SortDirection.parse(dir);

        QueryResult<DonorListItem> result = repository.findDonors(
                q, normalizedGroup, cityId, available, sortEnum, dirEnum, size, page * size);
        return toPagedResponse(result, page, size, sortEnum.key(), dirEnum.sql());
    }

    @Transactional(readOnly = true)
    public byte[] exportDonorsCsv(
            String q, String bloodGroup, Long cityId, Boolean available,
            String sort, String dir) {
        String normalizedGroup = normalizeBloodGroup(bloodGroup);
        DonorSort sortEnum = DonorSort.parse(sort);
        SortDirection dirEnum = SortDirection.parse(dir);
        List<DonorListItem> rows = repository.findDonors(
                q, normalizedGroup, cityId, available, sortEnum, dirEnum, AdminListRepository.EXPORT_MAX_ROWS, 0).items();

        // Keep CNIC and mobile out of default CSV exports.
        return csvExporter.writeCsv(
                List.of("id", "user_id", "name", "email", "blood_group", "city", "weight_kg",
                        "date_of_birth", "available", "last_donation_date"),
                rows.stream()
                        .map(d -> List.<Object>of(
                                d.id(), d.userId(), d.name() == null ? "" : d.name(), d.email(),
                                d.bloodGroup(), d.city(), d.weightKg(), d.dateOfBirth(),
                                d.available(), d.lastDonationDate() == null ? "" : d.lastDonationDate()))
                        .toList());
    }

    @Transactional(readOnly = true)
    public PagedResponse<HospitalListItem> listHospitals(
            String q, Long cityId, String verificationStatus,
            String sort, String dir, int page, int size) {
        validatePagination(page, size);
        String normalizedStatus = normalizeAllowlisted(verificationStatus, VALID_VERIFICATION_STATUSES, "verificationStatus");
        HospitalSort sortEnum = HospitalSort.parse(sort);
        SortDirection dirEnum = SortDirection.parse(dir);

        QueryResult<HospitalListItem> result = repository.findHospitals(
                q, cityId, normalizedStatus, sortEnum, dirEnum, size, page * size);
        return toPagedResponse(result, page, size, sortEnum.key(), dirEnum.sql());
    }

    @Transactional(readOnly = true)
    public byte[] exportHospitalsCsv(
            String q, Long cityId, String verificationStatus,
            String sort, String dir) {
        String normalizedStatus = normalizeAllowlisted(verificationStatus, VALID_VERIFICATION_STATUSES, "verificationStatus");
        HospitalSort sortEnum = HospitalSort.parse(sort);
        SortDirection dirEnum = SortDirection.parse(dir);
        List<HospitalListItem> rows = repository.findHospitals(
                q, cityId, normalizedStatus, sortEnum, dirEnum, AdminListRepository.EXPORT_MAX_ROWS, 0).items();

        return csvExporter.writeCsv(
                List.of("id", "user_id", "name", "email", "city", "verification_status", "trust_score", "created_at"),
                rows.stream()
                        .map(h -> List.<Object>of(
                                h.id(), h.userId(), h.name(), h.email(), h.city(),
                                h.verificationStatus(), h.trustScore(), h.createdAt()))
                        .toList());
    }

    @Transactional(readOnly = true)
    public PagedResponse<BloodRequestListItem> listRequests(
            String q, String bloodGroup, String urgency, String status, Long hospitalId,
            LocalDate from, LocalDate to,
            String sort, String dir, int page, int size) {
        validatePagination(page, size);
        String normalizedGroup = normalizeBloodGroup(bloodGroup);
        String normalizedUrgency = normalizeUrgency(urgency);
        String normalizedStatus = normalizeAllowlisted(status, VALID_REQUEST_STATUSES, "status");
        RequestSort sortEnum = RequestSort.parse(sort);
        SortDirection dirEnum = SortDirection.parse(dir);

        QueryResult<BloodRequestListItem> result = repository.findRequests(
                q, normalizedGroup, normalizedUrgency, normalizedStatus, hospitalId,
                from, to, sortEnum, dirEnum, size, page * size);
        return toPagedResponse(result, page, size, sortEnum.key(), dirEnum.sql());
    }

    @Transactional(readOnly = true)
    public byte[] exportRequestsCsv(
            String q, String bloodGroup, String urgency, String status, Long hospitalId,
            LocalDate from, LocalDate to,
            String sort, String dir) {
        String normalizedGroup = normalizeBloodGroup(bloodGroup);
        String normalizedUrgency = normalizeUrgency(urgency);
        String normalizedStatus = normalizeAllowlisted(status, VALID_REQUEST_STATUSES, "status");
        RequestSort sortEnum = RequestSort.parse(sort);
        SortDirection dirEnum = SortDirection.parse(dir);
        List<BloodRequestListItem> rows = repository.findRequests(
                q, normalizedGroup, normalizedUrgency, normalizedStatus, hospitalId,
                from, to, sortEnum, dirEnum, AdminListRepository.EXPORT_MAX_ROWS, 0).items();

        return csvExporter.writeCsv(
                List.of("id", "hospital_id", "hospital_name", "city", "blood_group",
                        "units_needed", "units_fulfilled", "urgency", "status", "created_at", "expires_at"),
                rows.stream()
                        .map(r -> List.<Object>of(
                                r.id(), r.hospitalId(), r.hospitalName(), r.city(), r.bloodGroup(),
                                r.unitsNeeded(), r.unitsFulfilled(), r.urgency(), r.status(),
                                r.createdAt(), r.expiresAt()))
                        .toList());
    }

    @Transactional(readOnly = true)
    public PagedResponse<DonationListItem> listDonations(
            String q, String bloodGroup, Long hospitalId, LocalDate from, LocalDate to,
            String sort, String dir, int page, int size) {
        validatePagination(page, size);
        if (from != null && to != null && from.isAfter(to)) {
            throw badParam("from date must not be after to date");
        }
        String normalizedGroup = normalizeBloodGroup(bloodGroup);
        DonationSort sortEnum = DonationSort.parse(sort);
        SortDirection dirEnum = SortDirection.parse(dir);

        QueryResult<DonationListItem> result = repository.findDonations(
                q, normalizedGroup, hospitalId, from, to, sortEnum, dirEnum, size, page * size);
        return toPagedResponse(result, page, size, sortEnum.key(), dirEnum.sql());
    }

    @Transactional(readOnly = true)
    public byte[] exportDonationsCsv(
            String q, String bloodGroup, Long hospitalId, LocalDate from, LocalDate to,
            String sort, String dir) {
        if (from != null && to != null && from.isAfter(to)) {
            throw badParam("from date must not be after to date");
        }
        String normalizedGroup = normalizeBloodGroup(bloodGroup);
        DonationSort sortEnum = DonationSort.parse(sort);
        SortDirection dirEnum = SortDirection.parse(dir);
        List<DonationListItem> rows = repository.findDonations(
                q, normalizedGroup, hospitalId, from, to, sortEnum, dirEnum,
                AdminListRepository.EXPORT_MAX_ROWS, 0).items();

        return csvExporter.writeCsv(
                List.of("id", "match_id", "request_id", "donor_id", "donor_name",
                        "hospital_id", "hospital_name", "blood_group", "units", "donated_on", "verified_by"),
                rows.stream()
                        .map(d -> List.<Object>of(
                                d.id(), d.matchId(), d.requestId(), d.donorId(), d.donorName(),
                                d.hospitalId(), d.hospitalName(), d.bloodGroup(), d.units(),
                                d.donatedOn(), d.verifiedByDisplay()))
                        .toList());
    }

    @Transactional(readOnly = true)
    public PagedResponse<AuditLogListItem> listAuditLogs(
            String q, String entity, String action, Long entityId, Long actorUserId,
            LocalDate from, LocalDate to,
            String sort, String dir, int page, int size) {
        validatePagination(page, size);
        AuditLogSort sortEnum = AuditLogSort.parse(sort);
        SortDirection dirEnum = SortDirection.parse(dir);

        QueryResult<AuditLogListItem> result = repository.findAuditLogs(
                q, entity, action, entityId, actorUserId, from, to, sortEnum, dirEnum, size, page * size);
        return toPagedResponse(result, page, size, sortEnum.key(), dirEnum.sql());
    }

    @Transactional(readOnly = true)
    public byte[] exportAuditLogsCsv(
            String q, String entity, String action, Long entityId, Long actorUserId,
            LocalDate from, LocalDate to,
            String sort, String dir) {
        AuditLogSort sortEnum = AuditLogSort.parse(sort);
        SortDirection dirEnum = SortDirection.parse(dir);
        List<AuditLogListItem> rows = repository.findAuditLogs(
                q, entity, action, entityId, actorUserId, from, to,
                sortEnum, dirEnum, AdminListRepository.EXPORT_MAX_ROWS, 0).items();

        return csvExporter.writeCsv(
                List.of("id", "occurred_at", "entity", "entity_id", "action",
                        "old_value", "new_value", "actor_user_id", "actor", "actor_role", "ip_address"),
                rows.stream()
                        .map(a -> List.<Object>of(
                                a.id(),
                                a.occurredAt(),
                                a.entity() == null ? "" : a.entity(),
                                a.entityId() == null ? "" : a.entityId(),
                                a.action(),
                                a.oldValue() == null ? "" : a.oldValue(),
                                a.newValue() == null ? "" : a.newValue(),
                                a.actorUserId() == null ? "" : a.actorUserId(),
                                a.actorDisplay(),
                                a.actorRole() == null ? "SYSTEM" : a.actorRole(),
                                a.ipAddress() == null ? "" : a.ipAddress()))
                        .toList());
    }

    private <T> PagedResponse<T> toPagedResponse(
            QueryResult<T> result, int page, int size, String sortKey, String dir) {
        int totalPages = result.totalElements() == 0
                ? 0
                : (int) Math.ceil((double) result.totalElements() / size);
        return new PagedResponse<>(
                result.items(),
                page,
                size,
                result.totalElements(),
                totalPages,
                sortKey,
                dir);
    }

    private static void validatePagination(int page, int size) {
        if (page < 0) {
            throw badParam("page must be >= 0");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw badParam("size must be between 1 and " + MAX_PAGE_SIZE);
        }
    }

    private static String normalizeBloodGroup(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return BloodGroup.fromValue(raw.trim()).value();
        } catch (IllegalArgumentException exception) {
            throw badParam("Invalid bloodGroup: " + raw);
        }
    }

    private static String normalizeUrgency(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Urgency.valueOf(raw.trim().toUpperCase(Locale.ROOT)).name();
        } catch (IllegalArgumentException exception) {
            throw badParam("Invalid urgency: " + raw);
        }
    }

    private static String normalizeAllowlisted(String raw, Set<String> allowed, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        if (!allowed.contains(upper)) {
            throw badParam("Invalid " + field + ": " + raw);
        }
        return upper;
    }

    private static ConstraintViolationException badParam(String message) {
        return new ConstraintViolationException(message, Set.of());
    }
}
