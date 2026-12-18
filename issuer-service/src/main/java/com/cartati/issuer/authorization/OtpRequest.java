package com.cartati.issuer.authorization;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/** Corps de soumission OTP (CFL-48). L'OTP n'est jamais journalisé. */
public record OtpRequest(
        @NotBlank @Pattern(regexp = "^[0-9]{6}$") String otp) {

    @Override
    public String toString() {
        return "OtpRequest[otp redacted]";
    }
}
