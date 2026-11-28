package org.donornexa.backend.service;

import org.donornexa.backend.entity.Donor;
import org.donornexa.backend.entity.User;
import org.donornexa.backend.config.EligibilityProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DonorEligibilityServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 6, 15);

    private DonorEligibilityService service;
    private Donor donor;
    private User user;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-06-15T12:00:00Z"), ZoneOffset.UTC);
        service = new DonorEligibilityService(clock, new EligibilityProperties());
        donor = mock(Donor.class);
        user = mock(User.class);
        when(donor.getUser()).thenReturn(user);
    }

    @Test
    void rejectsDonorOneDayBeforeEighteenthBirthday() {
        when(donor.getDateOfBirth()).thenReturn(TODAY.minusYears(18).plusDays(1));

        assertFalse(service.hasEligibleAge(donor));
    }

    @Test
    void acceptsDonorExactlyEighteenYearsOld() {
        when(donor.getDateOfBirth()).thenReturn(TODAY.minusYears(18));

        assertTrue(service.hasEligibleAge(donor));
    }

    @Test
    void acceptsDonorExactlySixtyYearsOld() {
        when(donor.getDateOfBirth()).thenReturn(TODAY.minusYears(60));

        assertTrue(service.hasEligibleAge(donor));
    }

    @Test
    void rejectsDonorSixtyOneYearsOld() {
        when(donor.getDateOfBirth()).thenReturn(TODAY.minusYears(61));

        assertFalse(service.hasEligibleAge(donor));
    }

    @Test
    void rejectsWeightBelowFiftyKilograms() {
        when(donor.getWeightKg()).thenReturn(new BigDecimal("49.99"));

        assertFalse(service.meetsMinimumWeight(donor));
    }

    @Test
    void acceptsWeightOfExactlyFiftyKilograms() {
        when(donor.getWeightKg()).thenReturn(new BigDecimal("50.00"));

        assertTrue(service.meetsMinimumWeight(donor));
    }

    @Test
    void rejectsUnavailableDonor() {
        when(donor.isAvailable()).thenReturn(false);

        assertFalse(service.isAvailable(donor));
    }

    @Test
    void acceptsAvailableDonor() {
        when(donor.isAvailable()).thenReturn(true);

        assertTrue(service.isAvailable(donor));
    }

    @Test
    void rejectsDonorWithInactiveAccount() {
        when(user.isActive()).thenReturn(false);

        assertFalse(service.hasActiveAccount(donor));
    }

    @Test
    void acceptsDonorWithActiveAccount() {
        when(user.isActive()).thenReturn(true);

        assertTrue(service.hasActiveAccount(donor));
    }

    @Test
    void acceptsDonorWhoHasNeverDonated() {
        when(donor.getLastDonationDate()).thenReturn(null);

        assertTrue(service.hasPassedCooldown(donor));
        assertNull(service.eligibleAgainOn(donor));
    }

    @Test
    void rejectsDonationEightyNineDaysAgo() {
        when(donor.getLastDonationDate()).thenReturn(TODAY.minusDays(89));

        assertFalse(service.hasPassedCooldown(donor));
    }

    @Test
    void acceptsDonationExactlyNinetyDaysAgo() {
        when(donor.getLastDonationDate()).thenReturn(TODAY.minusDays(90));

        assertTrue(service.hasPassedCooldown(donor));
        assertEquals(TODAY, service.eligibleAgainOn(donor));
    }

    @Test
    void eligibleDateUsesConfiguredCooldown() {
        EligibilityProperties properties = new EligibilityProperties();
        properties.setCooldownDays(120);
        service = new DonorEligibilityService(
                Clock.fixed(Instant.parse("2026-06-15T12:00:00Z"), ZoneOffset.UTC), properties);
        when(donor.getLastDonationDate()).thenReturn(LocalDate.of(2026, 1, 1));

        assertEquals(LocalDate.of(2026, 5, 1), service.eligibleAgainOn(donor));
    }

    @Test
    void rejectsFutureDonationDate() {
        when(donor.getLastDonationDate()).thenReturn(TODAY.plusDays(1));

        assertFalse(service.hasPassedCooldown(donor));
    }

    @Test
    void acceptsDonorWhenEveryRulePasses() {
        makeDonorEligible();

        assertTrue(service.isEligible(donor));
    }

    @Test
    void rejectsDonorWhenAgeRuleFails() {
        makeDonorEligible();
        when(donor.getDateOfBirth()).thenReturn(TODAY.minusYears(18).plusDays(1));

        assertFalse(service.isEligible(donor));
    }

    @Test
    void rejectsDonorWhenWeightRuleFails() {
        makeDonorEligible();
        when(donor.getWeightKg()).thenReturn(new BigDecimal("49.99"));

        assertFalse(service.isEligible(donor));
    }

    @Test
    void rejectsDonorWhenAvailabilityRuleFails() {
        makeDonorEligible();
        when(donor.isAvailable()).thenReturn(false);

        assertFalse(service.isEligible(donor));
    }

    @Test
    void rejectsDonorWhenAccountRuleFails() {
        makeDonorEligible();
        when(user.isActive()).thenReturn(false);

        assertFalse(service.isEligible(donor));
    }

    @Test
    void rejectsDonorWhenCooldownRuleFails() {
        makeDonorEligible();
        when(donor.getLastDonationDate()).thenReturn(TODAY.minusDays(89));

        assertFalse(service.isEligible(donor));
    }

    private void makeDonorEligible() {
        when(donor.getDateOfBirth()).thenReturn(TODAY.minusYears(30));
        when(donor.getWeightKg()).thenReturn(new BigDecimal("70.00"));
        when(donor.isAvailable()).thenReturn(true);
        when(user.isActive()).thenReturn(true);
        when(donor.getLastDonationDate()).thenReturn(TODAY.minusDays(90));
    }
}
