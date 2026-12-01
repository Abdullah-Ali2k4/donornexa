package org.donornexa.backend;

import org.donornexa.backend.demo.DemoDataSeeder;
import org.donornexa.backend.entity.Donor;
import org.donornexa.backend.repository.DonorRepository;
import org.donornexa.backend.service.DonorEligibilityService;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Proves the {@code demo} profile seeder and the committed {@code sql/donornexa.sql} dump.
 *
 * <p>To regenerate the dump after a schema or seed change run from {@code backend/}:
 * {@code ./mvnw test -Dtest=DemoSeedAndDumpIntegrationTest -Ddonornexa.regenerateDump=true}
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:demo-seed;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "spring.jpa.show-sql=false"
})
@ActiveProfiles("demo")
class DemoSeedAndDumpIntegrationTest {
    private static final Path DUMP = Path.of("..", "sql", "donornexa.sql");

    @LocalServerPort private int port;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DemoDataSeeder seeder;
    @Autowired private DonorRepository donors;
    @Autowired private DonorEligibilityService eligibility;
    @Autowired private Clock clock;

    private long count(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }

    private static String dumpPath() {
        return DUMP.toString().replace('\\', '/');
    }

    @Test
    void seedsRequiredVolumesAndCoversEveryStatusAndBloodGroup() {
        assertTrue(count("SELECT COUNT(*) FROM donors d JOIN users u ON u.id=d.user_id "
                + "WHERE u.email LIKE 'demo-donor-%'") >= 30);
        assertTrue(count("SELECT COUNT(*) FROM hospitals h JOIN users u ON u.id=h.user_id "
                + "WHERE u.email LIKE 'demo-hosp-%'") >= 5);
        assertTrue(count("SELECT COUNT(*) FROM blood_requests") >= 20);
        assertEquals(8, count("SELECT COUNT(DISTINCT blood_group) FROM donors"));
        assertTrue(count("SELECT COUNT(DISTINCT city_id) FROM donors") >= 5);
        assertEquals(5, count("SELECT COUNT(DISTINCT status) FROM blood_requests"));
        assertEquals(6, count("SELECT COUNT(DISTINCT status) FROM request_matches"));
        assertEquals(3, count("SELECT COUNT(DISTINCT verification_status) FROM hospitals"));
        assertTrue(count("SELECT COUNT(*) FROM donations") > 0);
        assertTrue(count("SELECT COUNT(*) FROM notifications") > 0);
        assertTrue(count("SELECT COUNT(*) FROM audit_logs WHERE actor_user_id IS NULL AND ip_address IS NULL") > 0);
        assertTrue(count("SELECT COUNT(*) FROM hospitals WHERE verification_status='REJECTED' "
                + "AND rejection_reason IS NOT NULL") >= 1);
        assertTrue(count("SELECT COUNT(*) FROM blood_inventory WHERE units_available = 0") > 0);
        assertEquals(0, count("SELECT COUNT(*) FROM (SELECT hospital_id FROM blood_requests "
                + "WHERE status='OPEN' AND urgency='CRITICAL' GROUP BY hospital_id HAVING COUNT(*) > 3)"));
        assertTrue(count("SELECT COUNT(DISTINCT FORMATDATETIME(created_at,'yyyy-ww')) FROM blood_requests") >= 4);
    }

    @Test
    void boundaryDonorsSitExactlyOnTheEligibilityLimits() {
        Map<String, Donor> byEmail = new HashMap<>();
        List<Long> ids = jdbc.queryForList("SELECT d.id FROM donors d JOIN users u ON u.id=d.user_id "
                + "WHERE u.email LIKE 'demo-donor-%'", Long.class);
        for (Donor donor : donors.findAllWithUserAndCityByIdIn(ids)) {
            byEmail.put(donor.getUser().getEmail(), donor);
        }
        LocalDate today = LocalDate.now(clock);
        Donor eighteen = byEmail.get("demo-donor-01@donornexa.pk");
        Donor sixty = byEmail.get("demo-donor-02@donornexa.pk");
        Donor fifty = byEmail.get("demo-donor-03@donornexa.pk");
        Donor unavailable = byEmail.get("demo-donor-04@donornexa.pk");
        Donor blocked = byEmail.get("demo-donor-05@donornexa.pk");
        Donor day89 = byEmail.get("demo-donor-06@donornexa.pk");
        Donor day90 = byEmail.get("demo-donor-07@donornexa.pk");

        assertEquals(today.minusYears(18), eighteen.getDateOfBirth());
        assertTrue(eligibility.hasEligibleAge(eighteen));
        assertEquals(today.minusYears(60), sixty.getDateOfBirth());
        assertTrue(eligibility.hasEligibleAge(sixty));
        assertEquals(0, fifty.getWeightKg().compareTo(new BigDecimal("50")));
        assertTrue(eligibility.meetsMinimumWeight(fifty));
        assertFalse(eligibility.isAvailable(unavailable));
        assertFalse(eligibility.isEligible(unavailable));
        assertFalse(blocked.getUser().isActive());
        assertFalse(eligibility.isEligible(blocked));

        // These dates were written by the real donation trigger, not by the seeder directly.
        assertEquals(today.minusDays(89), day89.getLastDonationDate());
        assertFalse(eligibility.hasPassedCooldown(day89));
        assertEquals(today.minusDays(90), day90.getLastDonationDate());
        assertTrue(eligibility.hasPassedCooldown(day90));
    }

    @Test
    void runningTheSeederAgainChangesNothing() {
        List<String> tables = List.of("users", "donors", "hospitals", "blood_inventory", "blood_requests",
                "request_matches", "donations", "notifications", "audit_logs");
        List<Long> before = tables.stream().map(t -> count("SELECT COUNT(*) FROM " + t)).toList();
        seeder.run(null);
        seeder.run(null);
        List<Long> after = tables.stream().map(t -> count("SELECT COUNT(*) FROM " + t)).toList();
        assertEquals(before, after);
    }

    @Test
    void publicBoardServesSeededEmergenciesWithoutPatientDetails() throws Exception {
        HttpResponse<String> response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/public/emergencies")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("bloodGroup"));
        assertFalse(response.body().contains("Bilal Ahmed"));
        assertFalse(response.body().contains("Sara Khan"));
        assertFalse(response.body().contains("0300-1234567"));
        assertTrue(count("SELECT COUNT(*) FROM blood_requests WHERE notes LIKE '%Patient:%'") > 0);
    }

    @Test
    void regenerateDumpOnDemand() throws Exception {
        Assumptions.assumeTrue(Boolean.getBoolean("donornexa.regenerateDump"),
                "set -Ddonornexa.regenerateDump=true to rewrite sql/donornexa.sql");
        Files.createDirectories(DUMP.getParent());
        Files.deleteIfExists(DUMP);
        jdbc.execute("SCRIPT SIMPLE NOPASSWORDS NOSETTINGS TO '" + dumpPath() + "'");
        // H2 writes the view before the tables it reads, so it stays invalid after a restore
        // until it is recompiled.
        Files.writeString(DUMP, "\n-- Views are written before their tables; recompile once everything exists.\n"
                + "ALTER VIEW \"PUBLIC\".\"V_REQUEST_FULFILMENT\" RECOMPILE;\n",
                java.nio.file.StandardOpenOption.APPEND);
        assertTrue(Files.size(DUMP) > 0);
    }

    @Test
    void committedDumpRestoresIntoAnEmptyDatabaseWithViewAndTrigger() throws Exception {
        Assumptions.assumeFalse(Boolean.getBoolean("donornexa.regenerateDump"),
                "dump is being regenerated in this run");
        assertTrue(Files.exists(DUMP), "sql/donornexa.sql is missing; regenerate it");
        String url = "jdbc:h2:mem:restore-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
        try (Connection connection = DriverManager.getConnection(url, "sa", "");
             Statement statement = connection.createStatement()) {
            statement.execute("RUNSCRIPT FROM '" + dumpPath() + "'");

            assertTrue(scalar(statement, "SELECT COUNT(*) FROM donors") >= 30);
            assertTrue(scalar(statement, "SELECT COUNT(*) FROM hospitals") >= 5);
            assertTrue(scalar(statement, "SELECT COUNT(*) FROM blood_requests") >= 20);
            assertEquals(scalar(statement, "SELECT COUNT(*) FROM blood_requests"),
                    scalar(statement, "SELECT COUNT(*) FROM v_request_fulfilment"));
            assertEquals(1, scalar(statement, "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TRIGGERS "
                    + "WHERE TRIGGER_NAME='TRG_DONATIONS_AFTER_INSERT'"));

            Flyway.configure().dataSource(url, "sa", "").load().validate();

            // The trigger must still fire after the restore: a donation advances last_donation_date.
            long donorId = scalar(statement, "SELECT MAX(d.id) FROM donors d JOIN users u ON u.id=d.user_id "
                    + "WHERE u.email LIKE 'demo-donor-%' AND d.last_donation_date IS NULL");
            long requestId = scalar(statement, "SELECT MIN(id) FROM blood_requests");
            long verifier = scalar(statement, "SELECT MIN(id) FROM users WHERE user_role='ADMIN'");
            statement.execute("INSERT INTO request_matches(request_id, donor_id, score, status) VALUES ("
                    + requestId + "," + donorId + ",50,'ACCEPTED')");
            long matchId = scalar(statement, "SELECT MAX(id) FROM request_matches");
            statement.execute("INSERT INTO donations(match_id, units, donated_on, verified_by) VALUES ("
                    + matchId + ",1,DATE '2026-01-15'," + verifier + ")");
            try (ResultSet rs = statement.executeQuery(
                    "SELECT last_donation_date FROM donors WHERE id=" + donorId)) {
                assertTrue(rs.next());
                assertEquals(LocalDate.of(2026, 1, 15), rs.getObject(1, LocalDate.class));
            }
        }
    }

    private static long scalar(Statement statement, String sql) throws Exception {
        try (ResultSet rs = statement.executeQuery(sql)) {
            assertTrue(rs.next());
            return rs.getLong(1);
        }
    }
}
