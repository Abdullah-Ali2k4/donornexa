package org.donornexa.backend;

import org.donornexa.backend.dto.DonorRegistrationRequest;
import org.donornexa.backend.dto.DonorResponse;
import org.donornexa.backend.dto.DonorUpdateRequest;
import org.donornexa.backend.entity.BloodGroup;
import org.donornexa.backend.exception.BusinessRuleException;
import org.donornexa.backend.repository.CityRepository;
import org.donornexa.backend.repository.DonorRepository;
import org.donornexa.backend.service.DonorEligibilityService;
import org.donornexa.backend.service.DonorService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:eligibility-enforcement;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE")
@Import(DonorEligibilityEnforcementTest.TimeConfig.class)
class DonorEligibilityEnforcementTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 6, 15);

    @TestConfiguration
    static class TimeConfig {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(Instant.parse("2026-06-15T12:00:00Z"), ZoneOffset.UTC);
        }
    }

    @Autowired private DonorService service;
    @Autowired private DonorEligibilityService eligibility;
    @Autowired private CityRepository cities;
    @Autowired private DonorRepository donors;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transactions;
    @LocalServerPort private int port;

    // No outer test transaction: assertions observe actual committed/rolled-back data.
    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM users");
    }

    private long cityId() {
        return cities.findAllByOrderByNameAsc().getFirst().getId();
    }

    private DonorRegistrationRequest registration(LocalDate birth, String weight, boolean available) {
        return new DonorRegistrationRequest(UUID.randomUUID() + "@example.test", "StrongPass123",
                BloodGroup.A_POSITIVE, cityId(), new BigDecimal(weight), birth, available,
                "Test Donor", "03001234567");
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
    }

    private HttpResponse<String> post(LocalDate birth, String weight, boolean available) throws Exception {
        String body = """
                {"email":"%s@example.test","password":"StrongPass123","bloodGroup":"A+",
                 "cityId":%d,"weightKg":%s,"dateOfBirth":"%s","available":%s}
                """.formatted(UUID.randomUUID(), cityId(), weight, birth, available);
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/api/donors"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    @ParameterizedTest
    @CsvSource({"2008-06-16,70,age", "1965-06-15,70,age", "2000-01-01,45,weight", "2000-01-01,49.99,weight"})
    void rejectsInvalidRegistrationWithoutRows(LocalDate birth, String weight, String rule) throws Exception {
        assertThrows(BusinessRuleException.class, () -> service.register(registration(birth, weight, true)));
        var result = post(birth, weight, true);
        assertEquals(409, result.statusCode(), result.body());
        assertTrue(result.body().contains(rule));
        assertEquals(0, count("users"));
        assertEquals(0, count("donors"));
    }

    @ParameterizedTest
    @CsvSource({"2008-06-15,50,true", "1966-06-15,50,true", "2000-01-01,70,false"})
    void acceptsBoundaryProfilesAndUnavailableRegistration(LocalDate birth, String weight, boolean available) throws Exception {
        var result = post(birth, weight, available);
        assertEquals(201, result.statusCode(), result.body());
        assertEquals(1, count("users"));
        assertEquals(1, count("donors"));
    }

    @ParameterizedTest
    @CsvSource({"2008-06-16,70", "1965-06-15,70", "2000-01-01,49.99"})
    void rejectsUpdatesAndRollsBackAllProfileChanges(LocalDate birth, String weight) throws Exception {
        DonorResponse created = service.register(registration(TODAY.minusYears(25), "70", true));
        DonorResponse before = service.findById(created.id());
        var update = new DonorUpdateRequest(BloodGroup.O_NEGATIVE, cityId(), new BigDecimal(weight),
                birth, false, "Changed name", "03001234567");
        assertThrows(BusinessRuleException.class, () -> service.update(created.id(), update));
        assertEquals(before, service.findById(created.id()));
        String body = """
                {"bloodGroup":"O-","cityId":%d,"weightKg":%s,"dateOfBirth":"%s",
                 "available":false,"name":"Changed name","phone":"03001234567"}
                """.formatted(cityId(), weight, birth);
        var result = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/api/donors/" + created.id()))
                .header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(409, result.statusCode(), result.body());
        assertEquals(before, service.findById(created.id()));
    }

    @ParameterizedTest
    @CsvSource({"2000-01-01,0", "2000-01-01,-1", "2099-01-01,70"})
    void preservesBadRequestValidation(LocalDate birth, String weight) throws Exception {
        assertEquals(400, post(birth, weight, true).statusCode());
        assertEquals(0, count("users"));
        assertEquals(0, count("donors"));
    }

    @Test
    void inactiveAccountCannotUpdateProfile() {
        DonorResponse created = service.register(registration(TODAY.minusYears(25), "70", true));
        jdbc.update("UPDATE users SET active=FALSE WHERE id=?", created.userId());
        DonorResponse before = service.findById(created.id());
        var update = new DonorUpdateRequest(BloodGroup.O_NEGATIVE, cityId(), new BigDecimal("72"),
                TODAY.minusYears(25), false, "Changed name", "03001234567");
        var failure = assertThrows(BusinessRuleException.class, () -> service.update(created.id(), update));
        assertEquals("Donor account must be active", failure.getMessage());
        assertEquals(before, service.findById(created.id()));
    }

    @Test
    void cooldownGatesMatchingButNotProfileMaintenance() {
        DonorResponse created = service.register(registration(TODAY.minusYears(25), "70", true));
        jdbc.update("UPDATE donors SET last_donation_date=? WHERE id=?", TODAY.minusDays(89), created.id());
        assertFalse(isEligible(created.id()));
        var update = new DonorUpdateRequest(BloodGroup.A_POSITIVE, cityId(), new BigDecimal("72"),
                TODAY.minusYears(25), true, null, null);
        assertEquals(new BigDecimal("72"), service.update(created.id(), update).weightKg());
        jdbc.update("UPDATE donors SET last_donation_date=? WHERE id=?", TODAY.minusDays(90), created.id());
        assertTrue(isEligible(created.id()));
        jdbc.update("UPDATE donors SET available=FALSE WHERE id=?", created.id());
        assertFalse(isEligible(created.id()));
    }

    private boolean isEligible(long id) {
        return Boolean.TRUE.equals(new TransactionTemplate(transactions)
                .execute(status -> eligibility.isEligible(donors.findById(id).orElseThrow())));
    }
}
