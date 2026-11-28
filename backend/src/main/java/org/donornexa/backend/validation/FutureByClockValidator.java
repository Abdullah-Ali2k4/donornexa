package org.donornexa.backend.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Clock;
import java.time.OffsetDateTime;

public class FutureByClockValidator implements ConstraintValidator<FutureByClock, OffsetDateTime> {
    private final Clock clock;

    @Autowired
    public FutureByClockValidator(Clock clock) {
        this.clock = clock;
    }

    @Override
    public boolean isValid(OffsetDateTime value, ConstraintValidatorContext context) {
        if (value == null) {
            return true;
        }
        return value.toInstant().isAfter(clock.instant());
    }
}
