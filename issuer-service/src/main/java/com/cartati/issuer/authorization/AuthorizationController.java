package com.cartati.issuer.authorization;

import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/authorizations")
public class AuthorizationController {

    private final AuthorizationService authorizationService;

    public AuthorizationController(AuthorizationService authorizationService) {
        this.authorizationService = authorizationService;
    }

    @PostMapping
    public ResponseEntity<AuthorizationResponse> authorize(
            @RequestHeader("X-Transaction-Id") UUID transactionIdHeader,
            @Valid @RequestBody AuthorizationRequest request) {
        if (!transactionIdHeader.equals(request.transactionId())) {
            throw new AuthorizationRequestMismatchException();
        }
        if (request.channel() == AuthorizationChannel.ECOMMERCE && request.cvv() == null) {
            throw new MissingAuthorizationCvvException();
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(authorizationService.authorize(request));
    }
}
