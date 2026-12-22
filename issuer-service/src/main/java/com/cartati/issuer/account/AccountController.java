package com.cartati.issuer.account;

import com.cartati.issuer.security.JwtValidator;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * CFL-46 : comptes porteurs, gérés par le personnel de la banque (ADMIN ou AGENT).
 * La Gateway n'expose que l'ouverture d'un compte et la liste des comptes d'un client (espace Agence) ;
 * le reste s'appelle depuis le réseau interne (script de démo).
 */
@RestController
@RequestMapping("/api/issuer/accounts")
public class AccountController {

    private final AccountService accountService;
    private final JwtValidator jwtValidator;

    public AccountController(AccountService accountService, JwtValidator jwtValidator) {
        this.accountService = accountService;
        this.jwtValidator = jwtValidator;
    }

    @PostMapping
    public ResponseEntity<AccountResponse> create(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @Valid @RequestBody CreateAccountRequest request) {
        jwtValidator.validateStaff(authorization);
        return ResponseEntity.status(HttpStatus.CREATED).body(accountService.create(request));
    }

    /** Espace Agence : les comptes d'un client et leurs cartes. Liste vide si le client n'a pas encore de compte. */
    @GetMapping
    public List<ClientAccountResponse> findByOwner(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestParam UUID ownerUserId) {
        jwtValidator.validateStaff(authorization);
        return accountService.findByOwner(ownerUserId);
    }

    @GetMapping("/{accountNumber}")
    public AccountResponse find(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @PathVariable String accountNumber) {
        jwtValidator.validateStaff(authorization);
        return accountService.find(accountNumber);
    }

    @PutMapping("/{accountNumber}/owner")
    public AccountResponse linkOwner(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @PathVariable String accountNumber,
            @Valid @RequestBody LinkOwnerRequest request) {
        jwtValidator.validateStaff(authorization);
        return accountService.linkOwner(accountNumber, request);
    }
}
