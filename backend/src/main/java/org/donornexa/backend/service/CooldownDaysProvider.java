package org.donornexa.backend.service;

import java.util.OptionalInt;

@FunctionalInterface
public interface CooldownDaysProvider {
    OptionalInt findCooldownDays();
}
