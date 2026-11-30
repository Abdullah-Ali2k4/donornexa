package org.donornexa.backend.service;

import org.donornexa.backend.dto.HospitalMeResponse;
import org.donornexa.backend.dto.HospitalRegistrationRequest;
import org.donornexa.backend.dto.HospitalResponse;
import org.donornexa.backend.entity.City;
import org.donornexa.backend.entity.Hospital;
import org.donornexa.backend.entity.User;
import org.donornexa.backend.entity.UserRole;
import org.donornexa.backend.exception.BusinessRuleException;
import org.donornexa.backend.exception.ResourceNotFoundException;
import org.donornexa.backend.repository.CityRepository;
import org.donornexa.backend.repository.HospitalRepository;
import org.donornexa.backend.repository.UserRepository;
import org.donornexa.backend.validation.InputPatterns;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;

@Service
public class HospitalService {
    private final UserRepository userRepository;
    private final HospitalRepository hospitalRepository;
    private final CityRepository cityRepository;
    private final PasswordEncoder passwordEncoder;
    private final FileStorageService storage;
    private final JdbcTemplate jdbc;

    public HospitalService(UserRepository userRepository, HospitalRepository hospitalRepository,
                           CityRepository cityRepository, PasswordEncoder passwordEncoder,
                           FileStorageService storage, JdbcTemplate jdbc) {
        this.userRepository = userRepository;
        this.hospitalRepository = hospitalRepository;
        this.cityRepository = cityRepository;
        this.passwordEncoder = passwordEncoder;
        this.storage = storage;
        this.jdbc = jdbc;
    }

    @Transactional
    public HospitalResponse register(HospitalRegistrationRequest request) {
        String email = InputPatterns.normalizeEmail(request.email());
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new BusinessRuleException("Email is already registered");
        }
        City city = cityRepository.findById(request.cityId())
                .orElseThrow(() -> new ResourceNotFoundException("City not found: " + request.cityId()));

        User user = new User(email, passwordEncoder.encode(request.password()), UserRole.HOSPITAL);
        user.updateName(request.name());
        userRepository.save(user);

        String licenceFile = storage.storeLicence(request.licence());
        Hospital hospital = new Hospital(
                user,
                request.name(),
                city,
                InputPatterns.normalizeMobile(request.phone()),
                request.licenceNo(),
                licenceFile);
        hospitalRepository.saveAndFlush(hospital);
        return toResponse(hospital);
    }

    @Transactional(readOnly = true)
    public HospitalMeResponse findOwnProfile(Long userId) {
        Hospital hospital = hospitalRepository.findByUserId(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Hospital not found"));
        List<HospitalMeResponse.InventoryItem> inventory = jdbc.query("""
                SELECT blood_group, units_available, updated_at
                FROM blood_inventory
                WHERE hospital_id = ?
                ORDER BY blood_group
                """, (rs, rowNum) -> new HospitalMeResponse.InventoryItem(
                rs.getString("blood_group"),
                rs.getInt("units_available"),
                rs.getObject("updated_at", OffsetDateTime.class)), hospital.getId());
        return new HospitalMeResponse(
                hospital.getId(),
                hospital.getUser().getId(),
                hospital.getUser().getEmail(),
                hospital.getName(),
                hospital.getCity().getId(),
                hospital.getCity().getName(),
                InputPatterns.formatMobile(hospital.getPhone()),
                hospital.getLicenceNo(),
                hospital.getVerificationStatus(),
                hospital.getTrustScore(),
                hospital.getCreatedAt(),
                hospital.getUpdatedAt(),
                inventory);
    }

    @Transactional(readOnly = true)
    public FileStorageService.StoredFile loadOwnLicence(Long userId) {
        Hospital hospital = hospitalRepository.findByUserId(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Hospital not found"));
        return loadLicence(hospital);
    }

    @Transactional(readOnly = true)
    public FileStorageService.StoredFile loadLicenceForAdmin(Long hospitalId) {
        Hospital hospital = hospitalRepository.findById(hospitalId)
                .orElseThrow(() -> new ResourceNotFoundException("Hospital not found: " + hospitalId));
        return loadLicence(hospital);
    }

    private FileStorageService.StoredFile loadLicence(Hospital hospital) {
        FileStorageService.StoredFile file = storage.load(hospital.getLicenceFile());
        if (file == null) {
            throw new ResourceNotFoundException("Hospital licence not found");
        }
        return file;
    }

    private HospitalResponse toResponse(Hospital hospital) {
        return new HospitalResponse(
                hospital.getId(),
                hospital.getUser().getId(),
                hospital.getUser().getEmail(),
                hospital.getName(),
                hospital.getCity().getId(),
                hospital.getCity().getName(),
                InputPatterns.formatMobile(hospital.getPhone()),
                hospital.getLicenceNo(),
                hospital.getVerificationStatus(),
                hospital.getTrustScore(),
                hospital.getCreatedAt(),
                hospital.getUpdatedAt());
    }
}
