package org.donornexa.backend.service;

import org.donornexa.backend.entity.Donor;
import org.donornexa.backend.config.EligibilityProperties;
import org.donornexa.backend.exception.BusinessRuleException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.Period;
import java.util.OptionalInt;

@Service
public class DonorEligibilityService {

    private static final int MINIMUM_AGE = 18;
    private static final int MAXIMUM_AGE = 60;
    private static final BigDecimal MINIMUM_WEIGHT_KG = new BigDecimal("50.00");

    private final Clock clock;
    private final EligibilityProperties properties;
    private final CooldownDaysProvider cooldownDaysProvider;

    public DonorEligibilityService(Clock clock, EligibilityProperties properties) {
        this(clock, properties, OptionalInt::empty);
    }

    @Autowired
    public DonorEligibilityService(
            Clock clock, EligibilityProperties properties, CooldownDaysProvider cooldownDaysProvider) {
        this.clock = clock;
        this.properties = properties;
        this.cooldownDaysProvider = cooldownDaysProvider;
    }

    public int getEffectiveCooldownDays() {
        return cooldownDaysProvider.findCooldownDays().orElse(properties.getCooldownDays());
    }

    public boolean hasEligibleAge(Donor donor) {
        return hasEligibleAge(donor, LocalDate.now(clock));
    }

    private boolean hasEligibleAge(Donor donor, LocalDate asOfDate) {
        int age = Period.between(donor.getDateOfBirth(), asOfDate).getYears();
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
        return hasPassedCooldown(donor, LocalDate.now(clock));
    }

    public LocalDate eligibleAgainOn(Donor donor) {
        LocalDate lastDonationDate = donor.getLastDonationDate();
        return lastDonationDate == null ? null : lastDonationDate.plusDays(properties.getCooldownDays());
    }

    private boolean hasPassedCooldown(Donor donor, LocalDate asOfDate) {
        LocalDate lastDonationDate = donor.getLastDonationDate();
        return lastDonationDate == null
                || !lastDonationDate.plusDays(getEffectiveCooldownDays()).isAfter(asOfDate);
    }

    // Profile maintenance must not require availability or a passed donation interval.
    // Those temporary restrictions apply only when selecting donors for matching.
    public void validateProfile(Donor donor) {
        if (!hasEligibleAge(donor)) {
            throw new BusinessRuleException("Donor age must be between 18 and 60 years");
        }
        if (!meetsMinimumWeight(donor)) {
            throw new BusinessRuleException("Donor weight must be at least 50 kg");
        }
        if (!hasActiveAccount(donor)) {
            throw new BusinessRuleException("Donor account must be active");
        }
    }

    public boolean isEligible(Donor donor) {
        return isEligible(donor, LocalDate.now(clock));
    }

    public boolean isEligible(Donor donor, LocalDate asOfDate) {
        return hasEligibleAge(donor, asOfDate)
                && meetsMinimumWeight(donor)
                && isAvailable(donor)
                && hasActiveAccount(donor)
                && hasPassedCooldown(donor, asOfDate);
    }
}
