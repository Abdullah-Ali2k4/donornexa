package org.donornexa.backend.config;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

@Component
@Validated
@ConfigurationProperties("donornexa.matching")
public class MatchingProperties {
    @Positive
    private int standardLimit = 5;

    @Positive
    private int criticalLimit = 10;

    public int getStandardLimit() {
        return standardLimit;
    }

    public void setStandardLimit(int standardLimit) {
        this.standardLimit = standardLimit;
    }

    public int getCriticalLimit() {
        return criticalLimit;
    }

    public void setCriticalLimit(int criticalLimit) {
        this.criticalLimit = criticalLimit;
    }

    @AssertTrue(message = "critical-limit must be greater than standard-limit")
    public boolean isCriticalLimitGreaterThanStandard() {
        return criticalLimit > standardLimit;
    }
}
