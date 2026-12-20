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

/** CFL-50 : remboursement total ou partiel d'un paiement capturé (contrat B→C). */
@RestController
@RequestMapping("/api/v1/refunds")
public class RefundController {

    private final SettlementService settlementService;

    public RefundController(SettlementService settlementService) {
        this.settlementService = settlementService;
    }

    @PostMapping
    public ResponseEntity<OperationResponse> refund(
            @RequestHeader("X-Transaction-Id") UUID transactionIdHeader,
            @Valid @RequestBody RefundRequest request) {
        if (!transactionIdHeader.equals(request.transactionId())) {
            throw new AuthorizationRequestMismatchException();
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(settlementService.refund(request));
    }
}
