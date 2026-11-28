package org.donornexa.backend;

import org.donornexa.backend.config.MatchingProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class MatchingPropertiesTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Config.class);

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(MatchingProperties.class)
    static class Config {
    }

    @Test
    void defaultsToFiveStandardAndTenCriticalOffers() {
        runner.run(context -> {
            assertEquals(5, context.getBean(MatchingProperties.class).getStandardLimit());
            assertEquals(10, context.getBean(MatchingProperties.class).getCriticalLimit());
        });
    }

    @Test
    void supportsConfiguredLimits() {
        runner.withPropertyValues("donornexa.matching.standard-limit=3",
                        "donornexa.matching.critical-limit=8")
                .run(context -> {
                    assertEquals(3, context.getBean(MatchingProperties.class).getStandardLimit());
                    assertEquals(8, context.getBean(MatchingProperties.class).getCriticalLimit());
                });
    }

    @Test
    void bindsTheDocumentedEnvironmentVariableNames() {
        runner.withInitializer(context -> context.getEnvironment().getPropertySources().addFirst(
                        new SystemEnvironmentPropertySource("matching-test-environment", Map.of(
                                "DONORNEXA_MATCHING_STANDARD_LIMIT", "3",
                                "DONORNEXA_MATCHING_CRITICAL_LIMIT", "8"))))
                .run(context -> {
                    assertEquals(3, context.getBean(MatchingProperties.class).getStandardLimit());
                    assertEquals(8, context.getBean(MatchingProperties.class).getCriticalLimit());
                });
    }

    @Test
    void rejectsNonpositiveLimits() {
        runner.withPropertyValues("donornexa.matching.standard-limit=0")
                .run(context -> assertNotNull(context.getStartupFailure()));
    }

    @Test
    void rejectsCriticalLimitThatDoesNotExceedStandardLimit() {
        runner.withPropertyValues("donornexa.matching.standard-limit=5",
                        "donornexa.matching.critical-limit=5")
                .run(context -> assertNotNull(context.getStartupFailure()));
    }
}
