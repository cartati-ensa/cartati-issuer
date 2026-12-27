package com.cartati.issuer.card;

import com.cartati.issuer.security.JwtValidator;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/issuer/cards")
public class PrepaidLevelController {

    private final PrepaidLevelService levelService;
    private final JwtValidator jwtValidator;

    public PrepaidLevelController(
            PrepaidLevelService levelService,
            JwtValidator jwtValidator) {

        this.levelService = levelService;
        this.jwtValidator = jwtValidator;
    }

    public record VerificationRequest(
            @NotNull UUID ownerUserId
    ) {
    }

    @PutMapping("/{cardToken}/verify")
    public ResponseEntity<Map<String, Object>> verify(

            @PathVariable("cardToken") String cardToken,

            @RequestHeader(
                    value = HttpHeaders.AUTHORIZATION,
                    required = false)
            String authorization,

            @Valid @RequestBody VerificationRequest request) {

        UUID staffId =
                jwtValidator.validateStaff(authorization);

        PrepaidLevel level = levelService.verify(
                cardToken,
                staffId,
                request.ownerUserId());

        return ResponseEntity.ok(Map.of(
                "cardToken", cardToken,
                "prepaidLevel", level.name()));
    }
}