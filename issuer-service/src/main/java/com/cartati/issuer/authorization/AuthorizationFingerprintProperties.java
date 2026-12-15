package com.cartati.issuer.authorization;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "cartati.issuer.authorization")
public record AuthorizationFingerprintProperties(@NotBlank @Size(min = 32) String fingerprintKey) {
}
