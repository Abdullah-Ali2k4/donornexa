package org.donornexa.backend.service;

import org.donornexa.backend.dto.PublicEmergencyResponse;
import org.donornexa.backend.dto.PublicStatsResponse;
import org.donornexa.backend.repository.PublicBoardRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;

@Service
public class PublicBoardService {

    private final PublicBoardRepository repository;
    private final Clock clock;

    public PublicBoardService(PublicBoardRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PublicStatsResponse getStats() {
        OffsetDateTime serverNow = OffsetDateTime.now(clock);
        return new PublicStatsResponse(
                repository.countActiveRequests(serverNow),
                repository.countRegisteredDonors(),
                repository.sumUnitsFulfilled(),
                serverNow);
    }

    @Transactional(readOnly = true)
    public List<PublicEmergencyResponse> getActiveEmergencies() {
        OffsetDateTime now = OffsetDateTime.now(clock);
        return repository.findActiveEmergencies(now, clock.getZone());
    }
}
