package com.cartati.issuer.cardholder;

import com.cartati.issuer.security.JwtValidator;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/cardholder")
public class CardholderController {

    private final CardholderService cardholderService;
    private final JwtValidator jwtValidator;

    public CardholderController(CardholderService cardholderService, JwtValidator jwtValidator) {
        this.cardholderService = cardholderService;
        this.jwtValidator = jwtValidator;
    }

    @GetMapping("/accounts/me")
    public List<CardholderAccountResponse> accounts(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        UUID ownerUserId = jwtValidator.validateClient(authorization);
        return cardholderService.accounts(ownerUserId);
    }

    @GetMapping("/cards")
    public List<CardholderCardResponse> cards(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        UUID ownerUserId = jwtValidator.validateClient(authorization);
        return cardholderService.cards(ownerUserId);
    }

    @GetMapping("/operations")
    public CardholderOperationPageResponse operations(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @PageableDefault(size = 20, sort = "respondedAt", direction = Sort.Direction.DESC)
            Pageable pageable) {
        UUID ownerUserId = jwtValidator.validateClient(authorization);
        return cardholderService.operations(ownerUserId, pageable);
    }
}
