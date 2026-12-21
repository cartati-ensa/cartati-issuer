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

/** CFL-49: issuer-side reversal endpoint defined by the B→C contract. */
@RestController
@RequestMapping("/api/v1/reversals")
public class ReversalController {

    private final ReversalService reversalService;

    public ReversalController(ReversalService reversalService) {
        this.reversalService = reversalService;
    }

    @PostMapping
    public ResponseEntity<OperationResponse> reverse(
            @RequestHeader("X-Transaction-Id") UUID transactionIdHeader,
            @Valid @RequestBody ReversalRequest request) {
        if (!transactionIdHeader.equals(request.transactionId())) {
            throw new AuthorizationRequestMismatchException();
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(reversalService.reverse(request));
    }
}
