package org.donornexa.backend.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;
import java.util.TimeZone;

@Configuration
public class ClockConfig {

    public static final ZoneId APP_ZONE = ZoneId.of("Asia/Karachi");

    static {
        // Make the JVM default timezone explicit so H2, logging, and any code that
        // still relies on the default all agree with the configured application zone.
        TimeZone.setDefault(TimeZone.getTimeZone(APP_ZONE));
    }

    @Bean
    Clock clock() {
        return Clock.system(APP_ZONE);
    }
}
