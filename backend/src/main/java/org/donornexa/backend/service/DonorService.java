package org.donornexa.backend.service;

import org.donornexa.backend.dto.DonorRegistrationRequest;
import org.donornexa.backend.dto.DonorResponse;
import org.donornexa.backend.dto.DonorUpdateRequest;
import org.donornexa.backend.entity.Donor;
import org.donornexa.backend.entity.User;
import org.donornexa.backend.entity.UserRole;
import org.donornexa.backend.exception.BusinessRuleException;
import org.donornexa.backend.exception.ResourceNotFoundException;
import org.donornexa.backend.repository.DonorRepository;
import org.donornexa.backend.repository.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DonorService {

    private final UserRepository userRepository;
    private final DonorRepository donorRepository;
    private final PasswordEncoder passwordEncoder;

    public DonorService(UserRepository userRepository, DonorRepository donorRepository,
                        PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.donorRepository = donorRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public DonorResponse register(DonorRegistrationRequest request) {
        String email = request.email().trim().toLowerCase();
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new BusinessRuleException("Email is already registered");
        }

        User user = userRepository.save(new User(
                email, passwordEncoder.encode(request.password()), UserRole.DONOR));
        Donor donor = donorRepository.save(new Donor(
                user,
                request.bloodGroup(),
                request.city().trim(),
                request.weightKg(),
                request.dateOfBirth(),
                request.available()));
        return toResponse(donor);
    }

    @Transactional(readOnly = true)
    public DonorResponse findById(Long id) {
        return toResponse(findDonor(id));
    }

    @Transactional
    public DonorResponse update(Long id, DonorUpdateRequest request) {
        Donor donor = findDonor(id);
        donor.update(
                request.bloodGroup(),
                request.city().trim(),
                request.weightKg(),
                request.dateOfBirth(),
                request.available());
        return toResponse(donor);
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
                donor.getCity(),
                donor.getWeightKg(),
                donor.getDateOfBirth(),
                donor.isAvailable(),
                donor.getLastDonationDate(),
                donor.getCreatedAt(),
                donor.getUpdatedAt());
    }
}
