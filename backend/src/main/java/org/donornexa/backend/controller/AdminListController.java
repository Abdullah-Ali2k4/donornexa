package org.donornexa.backend.controller;

import org.donornexa.backend.dto.AdminListDtos.AuditLogListItem;
import org.donornexa.backend.dto.AdminListDtos.BloodRequestListItem;
import org.donornexa.backend.dto.AdminListDtos.DonationListItem;
import org.donornexa.backend.dto.AdminListDtos.DonorListItem;
import org.donornexa.backend.dto.AdminListDtos.HospitalListItem;
import org.donornexa.backend.dto.AdminListDtos.UserListItem;
import org.donornexa.backend.dto.PagedResponse;
import org.donornexa.backend.service.AdminListService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

@RestController
@RequestMapping("/api/admin")
public class AdminListController {
    private static final MediaType TEXT_CSV_UTF8 = new MediaType("text", "csv", StandardCharsets.UTF_8);

    private final AdminListService service;

    public AdminListController(AdminListService service) {
        this.service = service;
    }

    @GetMapping("/users")
    public PagedResponse<UserListItem> listUsers(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String role,
            @RequestParam(required = false) Boolean active,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String sort,
            @RequestParam(defaultValue = "DESC") String dir,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.listUsers(q, role, active, from, to, sort, dir, page, size);
    }

    @GetMapping("/users/export")
    public ResponseEntity<byte[]> exportUsers(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String role,
            @RequestParam(required = false) Boolean active,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String sort,
            @RequestParam(defaultValue = "DESC") String dir) {
        return csvResponse("users.csv", service.exportUsersCsv(q, role, active, from, to, sort, dir));
    }

    @GetMapping("/donors")
    public PagedResponse<DonorListItem> listDonors(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String bloodGroup,
            @RequestParam(required = false) Long cityId,
            @RequestParam(required = false) Boolean available,
            @RequestParam(required = false) String sort,
            @RequestParam(defaultValue = "DESC") String dir,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.listDonors(q, bloodGroup, cityId, available, sort, dir, page, size);
    }

    @GetMapping("/donors/export")
    public ResponseEntity<byte[]> exportDonors(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String bloodGroup,
            @RequestParam(required = false) Long cityId,
            @RequestParam(required = false) Boolean available,
            @RequestParam(required = false) String sort,
            @RequestParam(defaultValue = "DESC") String dir) {
        return csvResponse("donors.csv", service.exportDonorsCsv(q, bloodGroup, cityId, available, sort, dir));
    }

    @GetMapping("/hospitals")
    public PagedResponse<HospitalListItem> listHospitals(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Long cityId,
            @RequestParam(required = false) String verificationStatus,
            @RequestParam(required = false) String sort,
            @RequestParam(defaultValue = "DESC") String dir,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.listHospitals(q, cityId, verificationStatus, sort, dir, page, size);
    }

    @GetMapping("/hospitals/export")
    public ResponseEntity<byte[]> exportHospitals(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Long cityId,
            @RequestParam(required = false) String verificationStatus,
            @RequestParam(required = false) String sort,
            @RequestParam(defaultValue = "DESC") String dir) {
        return csvResponse("hospitals.csv", service.exportHospitalsCsv(q, cityId, verificationStatus, sort, dir));
    }

    @GetMapping("/requests")
    public PagedResponse<BloodRequestListItem> listRequests(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String bloodGroup,
            @RequestParam(required = false) String urgency,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long hospitalId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String sort,
            @RequestParam(defaultValue = "DESC") String dir,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.listRequests(q, bloodGroup, urgency, status, hospitalId, from, to, sort, dir, page, size);
    }

    @GetMapping("/requests/export")
    public ResponseEntity<byte[]> exportRequests(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String bloodGroup,
            @RequestParam(required = false) String urgency,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long hospitalId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String sort,
            @RequestParam(defaultValue = "DESC") String dir) {
        return csvResponse("requests.csv",
                service.exportRequestsCsv(q, bloodGroup, urgency, status, hospitalId, from, to, sort, dir));
    }

    @GetMapping("/donations")
    public PagedResponse<DonationListItem> listDonations(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String bloodGroup,
            @RequestParam(required = false) Long hospitalId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String sort,
            @RequestParam(defaultValue = "DESC") String dir,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.listDonations(q, bloodGroup, hospitalId, from, to, sort, dir, page, size);
    }

    @GetMapping("/donations/export")
    public ResponseEntity<byte[]> exportDonations(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String bloodGroup,
            @RequestParam(required = false) Long hospitalId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String sort,
            @RequestParam(defaultValue = "DESC") String dir) {
        return csvResponse("donations.csv",
                service.exportDonationsCsv(q, bloodGroup, hospitalId, from, to, sort, dir));
    }

    @GetMapping("/audit-logs")
    public PagedResponse<AuditLogListItem> listAuditLogs(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String entity,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) Long entityId,
            @RequestParam(required = false) Long actorUserId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String sort,
            @RequestParam(defaultValue = "DESC") String dir,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.listAuditLogs(q, entity, action, entityId, actorUserId, from, to, sort, dir, page, size);
    }

    @GetMapping("/audit-logs/export")
    public ResponseEntity<byte[]> exportAuditLogs(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String entity,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) Long entityId,
            @RequestParam(required = false) Long actorUserId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String sort,
            @RequestParam(defaultValue = "DESC") String dir) {
        return csvResponse("audit-logs.csv",
                service.exportAuditLogsCsv(q, entity, action, entityId, actorUserId, from, to, sort, dir));
    }

    private ResponseEntity<byte[]> csvResponse(String filename, byte[] body) {
        return ResponseEntity.ok()
                .contentType(TEXT_CSV_UTF8)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build().toString())
                .body(body);
    }
}
