package org.donornexa.backend.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.donornexa.backend.dto.DemandVsSupplyPoint;
import org.donornexa.backend.dto.FulfilmentRateResponse;
import org.donornexa.backend.dto.RequestsPerWeekResponse;
import org.donornexa.backend.exception.ErrorResponses;
import org.donornexa.backend.service.AdminStatsService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/admin/stats")
public class AdminStatsController {

    private final AdminStatsService adminStatsService;

    public AdminStatsController(AdminStatsService adminStatsService) {
        this.adminStatsService = adminStatsService;
    }

    @GetMapping("/requests-per-week")
    public RequestsPerWeekResponse requestsPerWeek(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return adminStatsService.getRequestsPerWeek(from, to);
    }

    @GetMapping("/demand-vs-supply")
    public List<DemandVsSupplyPoint> demandVsSupply() {
        return adminStatsService.getDemandVsSupply();
    }

    @GetMapping("/fulfilment-rate")
    public FulfilmentRateResponse fulfilmentRate(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return adminStatsService.getFulfilmentRate(from, to);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<?> handleInvalidDateRange(IllegalArgumentException exception, HttpServletRequest request) {
        return ErrorResponses.respond(HttpStatus.BAD_REQUEST, exception.getMessage(), request);
    }
}
