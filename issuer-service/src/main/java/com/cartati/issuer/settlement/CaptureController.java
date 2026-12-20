package com.cartati.issuer.settlement;

import com.cartati.issuer.authorization.AuthorizationRequestMismatchException;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** CFL-50 : capture d'un paiement autorisé (contrat B→C). */
@RestController
@RequestMapping("/api/v1/captures")
public class CaptureController {

    private final SettlementService settlementService;

    public CaptureController(SettlementService settlementService) {
        this.settlementService = settlementService;
    }

    @PostMapping
    public ResponseEntity<OperationResponse> capture(
            @RequestHeader("X-Transaction-Id") UUID transactionIdHeader,
            @Valid @RequestBody CaptureRequest request) {
        if (!transactionIdHeader.equals(request.transactionId())) {
            throw new AuthorizationRequestMismatchException();
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(settlementService.capture(request));
    }
}
