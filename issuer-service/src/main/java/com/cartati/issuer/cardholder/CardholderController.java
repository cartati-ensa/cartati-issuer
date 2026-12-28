package com.cartati.issuer.cardholder;

import com.cartati.issuer.security.CurrentUserId;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/cardholder")
public class CardholderController {

    private final CardholderService cardholderService;

    public CardholderController(CardholderService cardholderService) {
        this.cardholderService = cardholderService;
    }

    @GetMapping("/accounts/me")
    public List<CardholderAccountResponse> accounts(
            @CurrentUserId UUID ownerUserId) {
        return cardholderService.accounts(ownerUserId);
    }

    @GetMapping("/cards")
    public List<CardholderCardResponse> cards(
            @CurrentUserId UUID ownerUserId) {
        return cardholderService.cards(ownerUserId);
    }

    @GetMapping("/operations")
    public CardholderOperationPageResponse operations(
            @CurrentUserId UUID ownerUserId,
            @PageableDefault(size = 20, sort = "respondedAt", direction = Sort.Direction.DESC)
            Pageable pageable) {
        return cardholderService.operations(ownerUserId, pageable);
    }
}
