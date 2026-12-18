package com.cartati.issuer.authorization;

import java.time.Instant;

/** CFL-48 : OTP affiché au porteur authentifié. Jamais renvoyé à A/B, jamais journalisé. */
public record CardholderOtpResponse(String otp, Instant otpExpiresAt) {
}
