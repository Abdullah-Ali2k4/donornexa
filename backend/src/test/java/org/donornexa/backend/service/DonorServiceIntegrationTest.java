package org.donornexa.backend.service;

import org.donornexa.backend.dto.DonorRegistrationRequest;
import org.donornexa.backend.dto.DonorResponse;
import org.donornexa.backend.entity.BloodGroup;
import org.donornexa.backend.repository.DonorRepository;
import org.donornexa.backend.repository.CityRepository;
import org.donornexa.backend.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
class DonorServiceIntegrationTest {

    @Autowired
    private DonorService donorService;

    @Autowired
    private DonorRepository donorRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private CityRepository cityRepository;

    @BeforeEach
    @AfterEach
    void tearDown() {
        donorRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void registersDonorAgainstDisposableInMemoryDatabase() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            String url = connection.getMetaData().getURL();
            assertTrue(url.startsWith("jdbc:h2:mem:donornexa-test"),
                    "Expected in-memory test database URL, got: " + url);
        }

        DonorRegistrationRequest request = new DonorRegistrationRequest(
                "isolated-test@donornexa.org",
                "StrongPass123",
                BloodGroup.O_POSITIVE,
                cityRepository.findAllByOrderByNameAsc().getFirst().getId(),
                new BigDecimal("68.50"),
                LocalDate.of(1999, 4, 15),
                true,
                "Test Donor",
                "03001234567"
        );

        DonorResponse saved = donorService.register(request);

        assertNotNull(saved.id());
        assertEquals("isolated-test@donornexa.org", saved.email());
        assertEquals(1, donorRepository.count());
        assertEquals(saved.id(), donorService.findById(saved.id(), saved.userId()).id());
    }
}
