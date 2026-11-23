package org.donornexa.backend.service;

import org.donornexa.backend.entity.Donor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.Period;

@Service
public class DonorEligibilityService {

    private static final int MINIMUM_AGE = 18;
    private static final int MAXIMUM_AGE = 60;
    private static final BigDecimal MINIMUM_WEIGHT_KG = new BigDecimal("50.00");
    private static final long COOLDOWN_DAYS = 56;

    private final Clock clock;

    public DonorEligibilityService(Clock clock) {
        this.clock = clock;
    }

    public boolean hasEligibleAge(Donor donor) {
        int age = Period.between(donor.getDateOfBirth(), LocalDate.now(clock)).getYears();
        return age >= MINIMUM_AGE && age <= MAXIMUM_AGE;
    }

    public boolean meetsMinimumWeight(Donor donor) {
        return donor.getWeightKg().compareTo(MINIMUM_WEIGHT_KG) >= 0;
    }

    public boolean isAvailable(Donor donor) {
        return donor.isAvailable();
    }

    public boolean hasActiveAccount(Donor donor) {
        return donor.getUser().isActive();
    }

    public boolean hasPassedCooldown(Donor donor) {
        LocalDate lastDonationDate = donor.getLastDonationDate();
        return lastDonationDate == null
                || !lastDonationDate.plusDays(COOLDOWN_DAYS).isAfter(LocalDate.now(clock));
    }

    public boolean isEligible(Donor donor) {
        return hasEligibleAge(donor)
                && meetsMinimumWeight(donor)
                && isAvailable(donor)
                && hasActiveAccount(donor)
                && hasPassedCooldown(donor);
    }
}
