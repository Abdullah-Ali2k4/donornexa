package org.donornexa.backend;

import org.donornexa.backend.config.EligibilityProperties;
import org.donornexa.backend.entity.Donor;
import org.donornexa.backend.service.DonorEligibilityService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class EligibilityConfigurationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Config.class);

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(EligibilityProperties.class)
    static class Config {
        @Bean
        DonorEligibilityService service(EligibilityProperties properties) {
            return new DonorEligibilityService(
                    Clock.fixed(Instant.parse("2026-06-15T12:00:00Z"), ZoneOffset.UTC), properties);
        }
    }

    @Test
    void defaultsToNinetyDays() {
        runner.run(context -> {
            assertEquals(90, context.getBean(EligibilityProperties.class).getCooldownDays());
            assertTrue(context.getBean(DonorEligibilityService.class).hasPassedCooldown(donor()));
        });
    }

    @Test
    void propertyOverrideChangesEligibilityWithoutCodeChanges() {
        runner.withPropertyValues("donornexa.eligibility.cooldown-days=100").run(context -> {
            assertEquals(100, context.getBean(EligibilityProperties.class).getCooldownDays());
            assertFalse(context.getBean(DonorEligibilityService.class).hasPassedCooldown(donor()));
        });
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    void rejectsNonpositiveConfiguration(int days) {
        runner.withPropertyValues("donornexa.eligibility.cooldown-days=" + days)
                .run(context -> assertNotNull(context.getStartupFailure()));
    }

    private Donor donor() {
        Donor donor = mock(Donor.class);
        when(donor.getLastDonationDate()).thenReturn(LocalDate.of(2026, 6, 15).minusDays(90));
        return donor;
    }
}
