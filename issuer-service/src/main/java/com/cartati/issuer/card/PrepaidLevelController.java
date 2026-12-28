package com.cartati.issuer.card;

import com.cartati.issuer.security.CurrentUserId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import java.util.Map;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/issuer/cards")
public class PrepaidLevelController {

    private final PrepaidLevelService levelService;

    public PrepaidLevelController(
            PrepaidLevelService levelService) {

        this.levelService = levelService;
    }

    public record VerificationRequest(
            @NotNull UUID ownerUserId
    ) {
    }

    @PutMapping("/{cardToken}/verify")
    public ResponseEntity<Map<String, Object>> verify(

            @PathVariable("cardToken") String cardToken,

            @CurrentUserId UUID staffId,

            @Valid @RequestBody VerificationRequest request) {

        PrepaidLevel level = levelService.verify(
                cardToken,
                staffId,
                request.ownerUserId());

        return ResponseEntity.ok(Map.of(
                "cardToken", cardToken,
                "prepaidLevel", level.name()));
    }
}