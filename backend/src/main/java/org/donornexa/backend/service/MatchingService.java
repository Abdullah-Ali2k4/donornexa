package org.donornexa.backend.service;

import org.donornexa.backend.config.MatchingProperties;
import org.donornexa.backend.entity.Donor;
import org.donornexa.backend.exception.BusinessRuleException;
import org.donornexa.backend.repository.DonorRepository;
import org.donornexa.backend.repository.MatchingRepository;
import org.donornexa.backend.repository.MatchingRepository.MatchScore;
import org.donornexa.backend.repository.MatchingRepository.RequestContext;
import org.donornexa.backend.repository.MatchingRepository.ResponseHistory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class MatchingService {
    private static final int EXACT_GROUP_POINTS = 40;
    private static final int SAME_CITY_POINTS = 25;
    private static final int RECENCY_POINTS = 20;
    private static final int RESPONSE_RATE_POINTS = 15;
    private static final long RECENCY_CAP_DAYS = 180;
    private static final int STORED_SCORE_SCALE = 4;

    private final MatchingRepository matchingRepository;
    private final DonorRepository donorRepository;
    private final DonorEligibilityService eligibilityService;
    private final MatchingProperties properties;
    private final AuditService auditService;
    private final Clock clock;

    public MatchingService(MatchingRepository matchingRepository, DonorRepository donorRepository,
                           DonorEligibilityService eligibilityService, MatchingProperties properties,
                           AuditService auditService, Clock clock) {
        this.matchingRepository = matchingRepository;
        this.donorRepository = donorRepository;
        this.eligibilityService = eligibilityService;
        this.properties = properties;
        this.auditService = auditService;
        this.clock = clock;
    }

    @Transactional
    public List<MatchScore> matchAndNotify(long requestId, Long actorUserId, String ipAddress) {
        RequestContext request = matchingRepository.lockRequest(requestId);
        java.time.Instant evaluationInstant = clock.instant();
        if (!"OPEN".equals(request.status())) {
            throw new BusinessRuleException("Only open blood requests can be matched");
        }
        if (!evaluationInstant.isBefore(request.expiresAt())) {
            throw new BusinessRuleException("Expired blood requests cannot be matched");
        }

        List<MatchScore> existingMatches = matchingRepository.findExistingMatches(requestId);
        if (!existingMatches.isEmpty()) {
            return existingMatches;
        }

        List<Long> compatibleIds = matchingRepository.findCompatibleDonorIds(request.recipientGroup());
        if (compatibleIds.isEmpty()) {
            return List.of();
        }

        Map<Long, Donor> donorsById = donorRepository.findAllWithUserAndCityByIdIn(compatibleIds).stream()
                .collect(Collectors.toMap(Donor::getId, Function.identity()));
        LocalDate evaluationDate = evaluationInstant.atZone(clock.getZone()).toLocalDate();
        Map<Long, ResponseHistory> historyByDonor = matchingRepository.loadResponseHistory(compatibleIds);
        List<ScoredDonor> scoredDonors = compatibleIds.stream()
                .map(donorsById::get)
                .filter(donor -> donor != null && eligibilityService.isEligible(donor, evaluationDate))
                .map(donor -> new ScoredDonor(donor, score(donor, request, historyByDonor, evaluationDate)))
                .sorted(Comparator.comparing(ScoredDonor::score).reversed()
                        .thenComparing(scored -> scored.donor().getId()))
                .toList();

        int outreachLimit = "CRITICAL".equals(request.urgency())
                ? properties.getCriticalLimit()
                : properties.getStandardLimit();
        List<ScoredDonor> selected = scoredDonors.stream().limit(outreachLimit).toList();
        List<MatchScore> createdMatches = new java.util.ArrayList<>(selected.size());
        for (ScoredDonor scored : selected) {
            Donor donor = scored.donor();
            long matchId = matchingRepository.insertPendingMatch(request.id(), donor.getId(), scored.score());
            matchingRepository.insertNotification(donor.getUser().getId(), request.id());
            auditService.record("REQUEST_MATCH", matchId, "CREATE", null, "PENDING", actorUserId, ipAddress);
            createdMatches.add(new MatchScore(donor.getId(), scored.score()));
        }
        return List.copyOf(createdMatches);
    }

    private BigDecimal score(Donor donor, RequestContext request, Map<Long, ResponseHistory> historyByDonor,
                             LocalDate evaluationDate) {
        BigDecimal total = donor.getBloodGroup() == request.recipientGroup()
                ? BigDecimal.valueOf(EXACT_GROUP_POINTS)
                : BigDecimal.ZERO;
        if (donor.getCity().getId() == request.hospitalCityId()) {
            total = total.add(BigDecimal.valueOf(SAME_CITY_POINTS));
        }
        long elapsedDays = donor.getLastDonationDate() == null
                ? RECENCY_CAP_DAYS
                : ChronoUnit.DAYS.between(donor.getLastDonationDate(), evaluationDate);
        long cappedDays = Math.min(elapsedDays, RECENCY_CAP_DAYS);
        ResponseHistory history = historyByDonor.get(donor.getId());
        BigDecimal responses = history == null ? BigDecimal.ZERO : BigDecimal.valueOf(history.responses());
        BigDecimal noResponses = history == null ? BigDecimal.ZERO : BigDecimal.valueOf(history.noResponses());
        BigDecimal resolvedOffers = responses.add(noResponses);
        if (resolvedOffers.signum() == 0) {
            responses = BigDecimal.ONE;
            resolvedOffers = BigDecimal.valueOf(2);
        }

        BigDecimal recencyNumerator = BigDecimal.valueOf(cappedDays).multiply(BigDecimal.valueOf(RECENCY_POINTS));
        BigDecimal responseNumerator = responses.multiply(BigDecimal.valueOf(RESPONSE_RATE_POINTS))
                .multiply(BigDecimal.valueOf(RECENCY_CAP_DAYS));
        BigDecimal combinedDenominator = resolvedOffers.multiply(BigDecimal.valueOf(RECENCY_CAP_DAYS));
        BigDecimal fractionalScore = recencyNumerator.multiply(resolvedOffers).add(responseNumerator)
                .divide(combinedDenominator, STORED_SCORE_SCALE, RoundingMode.HALF_UP);
        return total.add(fractionalScore).setScale(STORED_SCORE_SCALE, RoundingMode.HALF_UP);
    }

    private record ScoredDonor(Donor donor, BigDecimal score) {
    }
}
