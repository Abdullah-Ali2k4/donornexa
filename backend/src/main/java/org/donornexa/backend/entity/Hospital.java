package org.donornexa.backend.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import org.donornexa.backend.config.ClockConfig;

import java.time.OffsetDateTime;

@Entity
@Table(name = "hospitals")
public class Hospital {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, unique = true)
    private User user;

    @Column(nullable = false, length = 150)
    private String name;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "city_id", nullable = false)
    private City city;

    @Column(nullable = false, length = 30)
    private String phone;

    @Enumerated(EnumType.STRING)
    @Column(name = "verification_status", nullable = false, length = 20)
    private HospitalVerificationStatus verificationStatus;

    @Column(name = "licence_no", length = 100)
    private String licenceNo;

    @Column(name = "licence_file", length = 255)
    private String licenceFile;

    @Column(name = "trust_score", nullable = false)
    private int trustScore;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    protected Hospital() {
    }

    public Hospital(User user, String name, City city, String phone, String licenceNo, String licenceFile) {
        this.user = user;
        this.name = name.trim();
        this.city = city;
        this.phone = phone;
        this.licenceNo = licenceNo.trim();
        this.licenceFile = licenceFile;
        this.verificationStatus = HospitalVerificationStatus.PENDING;
        this.trustScore = 100;
        this.createdAt = OffsetDateTime.now(ClockConfig.APP_ZONE);
        this.updatedAt = createdAt;
    }

    public Long getId() {
        return id;
    }

    public User getUser() {
        return user;
    }

    public String getName() {
        return name;
    }

    public City getCity() {
        return city;
    }

    public String getPhone() {
        return phone;
    }

    public HospitalVerificationStatus getVerificationStatus() {
        return verificationStatus;
    }

    public String getLicenceNo() {
        return licenceNo;
    }

    public String getLicenceFile() {
        return licenceFile;
    }

    public int getTrustScore() {
        return trustScore;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }
}
