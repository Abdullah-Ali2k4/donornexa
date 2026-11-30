package org.donornexa.backend.service;

import org.donornexa.backend.dto.DonorRegistrationRequest;
import org.donornexa.backend.dto.DonationHistoryItem;
import org.donornexa.backend.dto.DonationHistoryResponse;
import org.donornexa.backend.dto.DonorMatchResponse;
import org.donornexa.backend.dto.DonorResponse;
import org.donornexa.backend.dto.DonorUpdateRequest;
import org.donornexa.backend.entity.City;
import org.donornexa.backend.entity.Donor;
import org.donornexa.backend.entity.User;
import org.donornexa.backend.entity.UserRole;
import org.donornexa.backend.exception.BusinessRuleException;
import org.donornexa.backend.exception.ResourceNotFoundException;
import org.donornexa.backend.repository.CityRepository;
import org.donornexa.backend.repository.DonorRepository;
import org.donornexa.backend.repository.DonorHistoryRepository;
import org.donornexa.backend.repository.UserRepository;
import org.donornexa.backend.validation.InputPatterns;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.List;

@Service
public class DonorService {

    private final UserRepository userRepository;
    private final DonorRepository donorRepository;
    private final PasswordEncoder passwordEncoder;
    private final CityRepository cityRepository;
    private final DonorEligibilityService eligibilityService;
    private final DonorHistoryRepository historyRepository;
    private final FileStorageService storage;

    public DonorService(UserRepository userRepository, DonorRepository donorRepository,
                        PasswordEncoder passwordEncoder, CityRepository cityRepository,
                        DonorEligibilityService eligibilityService,
                        DonorHistoryRepository historyRepository, FileStorageService storage) {
        this.userRepository = userRepository;
        this.donorRepository = donorRepository;
        this.passwordEncoder = passwordEncoder;
        this.cityRepository = cityRepository;
        this.eligibilityService = eligibilityService;
        this.historyRepository = historyRepository;
        this.storage = storage;
    }

    @Transactional
    public DonorResponse register(DonorRegistrationRequest request) {
        String email = InputPatterns.normalizeEmail(request.email());
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new BusinessRuleException("Email is already registered");
        }

        String canonicalCnic = InputPatterns.normalizeCnic(request.cnic());
        if (canonicalCnic != null && donorRepository.existsByCnic(canonicalCnic)) {
            throw new BusinessRuleException("CNIC is already registered");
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
        donor.updateCnic(canonicalCnic);
        eligibilityService.validateProfile(donor);
        userRepository.save(user);
        donorRepository.save(donor);
        return toResponse(donor);
    }

    @Transactional(readOnly = true)
    public DonorResponse findById(Long id, Long userId) {
        return toResponse(findDonor(id, userId));
    }

    @Transactional
    public DonorResponse update(Long id, Long userId, DonorUpdateRequest request) {
        Donor donor = findDonor(id, userId);
        String canonicalCnic = InputPatterns.normalizeCnic(request.cnic());
        if (canonicalCnic != null && donorRepository.existsByCnicAndIdNot(canonicalCnic, id)) {
            throw new BusinessRuleException("CNIC is already registered");
        }

        City city = findCity(request.cityId());
        donor.update(
                request.bloodGroup(),
                city,
                request.weightKg(),
                request.dateOfBirth(),
                request.available());
        donor.getUser().updateName(request.name());
        donor.updatePhone(request.phone());
        donor.updateCnic(canonicalCnic);
        eligibilityService.validateProfile(donor);
        return toResponse(donor);
    }

    @Transactional(readOnly = true)
    public DonorResponse findOwnProfile(Long userId) {
        return toResponse(findDonorByUserId(userId));
    }

    @Transactional
    public DonorResponse updateAvailability(Long userId, boolean available) {
        Donor donor = findDonorByUserId(userId);
        donor.updateAvailability(available);
        return toResponse(donor);
    }

    @Transactional(readOnly = true)
    public DonationHistoryResponse findOwnDonationHistory(Long userId) {
        findDonorByUserId(userId);
        List<DonationHistoryItem> donations = historyRepository.findCompletedByUserId(userId);
        return new DonationHistoryResponse(donations.size(), badges(donations.size()), donations);
    }

    @Transactional(readOnly = true)
    public List<DonorMatchResponse> findOwnMatches(Long userId) {
        findDonorByUserId(userId);
        return historyRepository.findMatchesByUserId(userId);
    }

    @Transactional
    public void updatePhoto(Long userId, MultipartFile photo) {
        Donor donor = findDonorByUserId(userId);
        String oldPhoto = donor.getPhoto();
        String newPhoto = storage.storePhoto(photo);
        donor.updatePhoto(newPhoto);
        donorRepository.saveAndFlush(donor);
        storage.deleteAfterCommit(oldPhoto);
    }

    @Transactional(readOnly = true)
    public FileStorageService.StoredPhoto loadOwnPhoto(Long userId) {
        Donor donor = findDonorByUserId(userId);
        FileStorageService.StoredPhoto photo = storage.loadPhoto(donor.getPhoto());
        if (photo == null) {
            throw new ResourceNotFoundException("Donor photo not found");
        }
        return photo;
    }

    private City findCity(Long id) {
        return cityRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("City not found: " + id));
    }

    private Donor findDonor(Long id, Long userId) {
        // Deliberate 404 for missing and non-owned profiles, avoiding ID disclosure.
        return donorRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Donor not found: " + id));
    }

    private Donor findDonorByUserId(Long userId) {
        return donorRepository.findByUserId(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Donor profile not found"));
    }

    private List<String> badges(int totalDonations) {
        List<String> badges = new ArrayList<>(3);
        if (totalDonations >= 1) {
            badges.add("1st");
        }
        if (totalDonations >= 5) {
            badges.add("5th");
        }
        if (totalDonations >= 10) {
            badges.add("10th");
        }
        return List.copyOf(badges);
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
                InputPatterns.formatMobile(donor.getPhone()),
                InputPatterns.formatCnic(donor.getCnic()),
                eligibilityService.eligibleAgainOn(donor),
                eligibilityService.hasPassedCooldown(donor),
                donor.getPhoto() != null);
    }
}
