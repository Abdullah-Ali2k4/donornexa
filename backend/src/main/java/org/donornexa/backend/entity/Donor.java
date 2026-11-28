package org.donornexa.backend.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import org.donornexa.backend.config.ClockConfig;
import org.donornexa.backend.validation.InputPatterns;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

@Entity
@Table(name = "donors")
public class Donor {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, unique = true)
    private User user;

    @Convert(converter = BloodGroupConverter.class)
    @Column(name = "blood_group", nullable = false, length = 3)
    private BloodGroup bloodGroup;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "city_id", nullable = false)
    private City city;

    @Column(length = 13, unique = true)
    private String cnic;

    @Column(length = 20)
    private String phone;

    @Column(length = 255)
    private String photo;

    @Column(name = "weight_kg", nullable = false, precision = 5, scale = 2)
    private BigDecimal weightKg;

    @Column(name = "date_of_birth", nullable = false)
    private LocalDate dateOfBirth;

    @Column(nullable = false)
    private boolean available;

    @Column(name = "last_donation_date")
    private LocalDate lastDonationDate;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    protected Donor() {
    }

    public Donor(User user, BloodGroup bloodGroup, City city, BigDecimal weightKg,
                 LocalDate dateOfBirth, boolean available) {
        this.user = user;
        this.bloodGroup = bloodGroup;
        this.city = city;
        this.weightKg = weightKg;
        this.dateOfBirth = dateOfBirth;
        this.available = available;
        this.createdAt = OffsetDateTime.now(ClockConfig.APP_ZONE);
        this.updatedAt = createdAt;
    }

    public void update(BloodGroup bloodGroup, City city, BigDecimal weightKg,
                       LocalDate dateOfBirth, boolean available) {
        this.bloodGroup = bloodGroup;
        this.city = city;
        this.weightKg = weightKg;
        this.dateOfBirth = dateOfBirth;
        this.available = available;
        this.updatedAt = OffsetDateTime.now(ClockConfig.APP_ZONE);
    }

    public Long getId() {
        return id;
    }

    public User getUser() {
        return user;
    }

    public BloodGroup getBloodGroup() {
        return bloodGroup;
    }

    public City getCity() {
        return city;
    }

    public String getCnic() {
        return cnic;
    }

    public void updateCnic(String cnic) {
        if (cnic != null) {
            this.cnic = InputPatterns.normalizeCnic(cnic);
        }
    }

    public String getPhone() {
        return phone;
    }

    public void updatePhone(String phone) {
        if (phone != null) {
            this.phone = InputPatterns.normalizeMobile(phone);
        }
    }

    public BigDecimal getWeightKg() {
        return weightKg;
    }

    public LocalDate getDateOfBirth() {
        return dateOfBirth;
    }

    public boolean isAvailable() {
        return available;
    }

    public void updateAvailability(boolean available) {
        this.available = available;
        this.updatedAt = OffsetDateTime.now(ClockConfig.APP_ZONE);
    }

    public String getPhoto() {
        return photo;
    }

    public void updatePhoto(String photo) {
        this.photo = photo;
        this.updatedAt = OffsetDateTime.now(ClockConfig.APP_ZONE);
    }

    public LocalDate getLastDonationDate() {
        return lastDonationDate;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }
}
