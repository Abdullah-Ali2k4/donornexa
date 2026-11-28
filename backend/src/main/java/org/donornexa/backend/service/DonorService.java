package org.donornexa.backend.service;

import org.donornexa.backend.dto.DonorRegistrationRequest;
import org.donornexa.backend.dto.DonorResponse;
import org.donornexa.backend.dto.DonorUpdateRequest;
import org.donornexa.backend.entity.Donor;
import org.donornexa.backend.entity.City;
import org.donornexa.backend.entity.User;
import org.donornexa.backend.entity.UserRole;
import org.donornexa.backend.exception.BusinessRuleException;
import org.donornexa.backend.exception.ResourceNotFoundException;
import org.donornexa.backend.repository.DonorRepository;
import org.donornexa.backend.repository.CityRepository;
import org.donornexa.backend.repository.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DonorService {

    private final UserRepository userRepository;
    private final DonorRepository donorRepository;
    private final PasswordEncoder passwordEncoder;
    private final CityRepository cityRepository;
    private final DonorEligibilityService eligibilityService;

    public DonorService(UserRepository userRepository, DonorRepository donorRepository,
                        PasswordEncoder passwordEncoder, CityRepository cityRepository,
                        DonorEligibilityService eligibilityService) {
        this.userRepository = userRepository;
        this.donorRepository = donorRepository;
        this.passwordEncoder = passwordEncoder;
        this.cityRepository = cityRepository;
        this.eligibilityService = eligibilityService;
    }

    @Transactional
    public DonorResponse register(DonorRegistrationRequest request) {
        String email = request.email().trim().toLowerCase();
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new BusinessRuleException("Email is already registered");
        }

        City city = findCity(request.cityId());
        User user = new User(email, passwordEncoder.encode(request.password()), UserRole.DONOR);
        user.updateName(request.name());
        Donor donor = new Donor(
                user,
                request.bloodGroup(),
                city,
                request.weightKg(),
                request.dateOfBirth(),
                request.available());
        donor.updatePhone(request.phone());
        eligibilityService.validateProfile(donor);
        userRepository.save(user);
        donorRepository.save(donor);
        return toResponse(donor);
    }

    @Transactional(readOnly = true)
    public DonorResponse findById(Long id) {
        return toResponse(findDonor(id));
    }

    @Transactional
    public DonorResponse update(Long id, DonorUpdateRequest request) {
        Donor donor = findDonor(id);
        City city = findCity(request.cityId());
        donor.update(
                request.bloodGroup(),
                city,
                request.weightKg(),
                request.dateOfBirth(),
                request.available());
        donor.getUser().updateName(request.name());
        donor.updatePhone(request.phone());
        eligibilityService.validateProfile(donor);
        return toResponse(donor);
    }

    private City findCity(Long id) {
        return cityRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("City not found: " + id));
    }

    private Donor findDonor(Long id) {
        return donorRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Donor not found: " + id));
    }

    private DonorResponse toResponse(Donor donor) {
        return new DonorResponse(
                donor.getId(),
                donor.getUser().getId(),
                donor.getUser().getEmail(),
                donor.getBloodGroup(),
                donor.getCity().getId(),
                donor.getCity().getName(),
                donor.getWeightKg(),
                donor.getDateOfBirth(),
                donor.isAvailable(),
                donor.getLastDonationDate(),
                donor.getCreatedAt(),
                donor.getUpdatedAt(),
                donor.getUser().getName(),
                donor.getPhone());
    }
}
