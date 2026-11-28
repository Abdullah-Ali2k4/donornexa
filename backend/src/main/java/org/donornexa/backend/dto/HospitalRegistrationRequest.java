package org.donornexa.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.donornexa.backend.validation.ValidEmail;
import org.donornexa.backend.validation.ValidMobile;
import org.springframework.web.multipart.MultipartFile;

public record HospitalRegistrationRequest(
        @NotBlank @Size(max = 255) @ValidEmail String email,
        @NotBlank @Size(min = 8, max = 72) String password,
        @NotBlank @Size(max = 150) String name,
        @NotNull @Positive Long cityId,
        @NotBlank @ValidMobile String phone,
        @NotBlank @Size(max = 100) String licenceNo,
        @NotNull MultipartFile licence) {
}
