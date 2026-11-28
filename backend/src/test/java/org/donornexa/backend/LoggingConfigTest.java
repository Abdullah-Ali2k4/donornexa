package org.donornexa.backend;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.joran.JoranConfigurator;
import ch.qos.logback.classic.util.LogbackMDCAdapter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LoggingConfigTest {

    @TempDir
    Path tempLogDir;

    @Test
    void errorLogFileWritesWarnAndErrorWithNoInfoEntries() throws Exception {
        LoggerContext context = new LoggerContext();
        context.setMDCAdapter(new LogbackMDCAdapter());
        try {
            context.putProperty("donornexa.logging.dir", tempLogDir.toAbsolutePath().toString());
            JoranConfigurator configurator = new JoranConfigurator();
            configurator.setContext(context);
            try (var stream = getClass().getClassLoader().getResourceAsStream("logback-spring.xml")) {
                assertTrue(stream != null, "logback-spring.xml must exist on classpath");
                configurator.doConfigure(stream);
            }
            context.start();

            Logger logger = context.getLogger(LoggingConfigTest.class);
            logger.info("info-should-not-appear");
            logger.warn("warn-should-appear");
            logger.error("error-should-appear", new IllegalStateException("boom"));
        } finally {
            context.stop();
        }

        Path logFile = tempLogDir.resolve("error.log");
        assertTrue(Files.exists(logFile), "Expected error.log at " + logFile);
        String content = Files.readString(logFile);
        assertFalse(content.contains("info-should-not-appear"));
        assertTrue(content.contains("warn-should-appear"));
        assertTrue(content.contains("error-should-appear"));
        assertTrue(content.contains("IllegalStateException: boom"));
    }
}
