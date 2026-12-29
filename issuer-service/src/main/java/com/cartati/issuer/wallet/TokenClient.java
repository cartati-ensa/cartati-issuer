package com.cartati.issuer.wallet;

import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

/** CFL-55 : token et cryptogrammes, demandés à token-service (contrat : cartati-switch/contracts/tokenization.md). */
@Component
public class TokenClient {

    private static final Logger log = LoggerFactory.getLogger(TokenClient.class);
    private static final String TOKENS = "http://token-service/api/v1/tokens";

    private final RestClient restClient;

    public TokenClient(RestClient.Builder tokenRestClientBuilder) {
        this.restClient = tokenRestClientBuilder.build();
    }

    /** Échange le numéro contre un token, qui n'a aucune valeur seul. */
    public String tokenize(String pan, int expiryMonth, int expiryYear) {
        try {
            Tokenized created = restClient.post().uri(TOKENS)
                    .body(new TokenizeRequest(pan, expiryMonth, expiryYear))
                    .retrieve()
                    .body(Tokenized.class);
            if (created != null && created.token() != null) {
                return created.token();
            }
        } catch (RestClientException failure) {
            throw unavailable(failure);
        }
        throw unavailable(null);
    }

    /** Un cryptogramme pour un seul paiement. Vide si token-service ne connaît plus ce token. */
    public Optional<WalletCode> newCode(String token) {
        try {
            return Optional.ofNullable(restClient.post().uri(TOKENS + "/{token}/cryptograms", token)
                    .retrieve()
                    .body(WalletCode.class));
        } catch (HttpClientErrorException.NotFound unknownToken) {
            return Optional.empty();
        } catch (RestClientException failure) {
            throw unavailable(failure);
        }
    }

    /** Type de l'erreur seulement : son message pourrait reprendre ce qui a été envoyé. */
    private static ResponseStatusException unavailable(RestClientException failure) {
        log.warn("token-service n'a pas répondu correctement : {}",
                failure == null ? "réponse vide" : failure.getClass().getSimpleName());
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Portefeuille momentanement indisponible");
    }

    record TokenizeRequest(String pan, int expiryMonth, int expiryYear) {
        @Override
        public String toString() {
            return "TokenizeRequest[redacted]";
        }
    }

    record Tokenized(String token) {
    }

    /** Ce que contient le QR code, et jusqu'à quand il est valable. */
    public record WalletCode(String token, String cryptogram, Instant expiresAt) {
        @Override
        public String toString() {
            return "WalletCode[expiresAt=" + expiresAt + "]";
        }
    }
}
