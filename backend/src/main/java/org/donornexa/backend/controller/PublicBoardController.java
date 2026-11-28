package org.donornexa.backend.controller;

import org.donornexa.backend.dto.PublicEmergencyResponse;
import org.donornexa.backend.dto.PublicStatsResponse;
import org.donornexa.backend.service.PublicBoardService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/public")
public class PublicBoardController {

    private final PublicBoardService publicBoardService;

    public PublicBoardController(PublicBoardService publicBoardService) {
        this.publicBoardService = publicBoardService;
    }

    @GetMapping("/stats")
    public PublicStatsResponse stats() {
        return publicBoardService.getStats();
    }

    @GetMapping("/emergencies")
    public List<PublicEmergencyResponse> emergencies() {
        return publicBoardService.getActiveEmergencies();
    }
}
