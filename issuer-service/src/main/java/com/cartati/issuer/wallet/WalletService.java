package com.cartati.issuer.wallet;

import com.cartati.issuer.card.Card;
import com.cartati.issuer.card.CardHasher;
import com.cartati.issuer.card.CardRepository;
import com.cartati.issuer.card.CardStatus;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * CFL-55 : portefeuille mobile. La banque ne garde que l'empreinte du numéro : pour ajouter une carte, le client
 * prouve qu'il l'a en main (numéro et CVV), et le numéro repart aussitôt vers token-service sans être conservé.
 *
 * <p>Pas de transaction ici : une connexion à la base ne doit pas attendre la réponse de token-service.
 */
@Service
public class WalletService {

    private static final Logger log = LoggerFactory.getLogger(WalletService.class);

    private final CardRepository cardRepository;
    private final CardHasher cardHasher;
    private final TokenClient tokenClient;

    public WalletService(CardRepository cardRepository, CardHasher cardHasher, TokenClient tokenClient) {
        this.cardRepository = cardRepository;
        this.cardHasher = cardHasher;
        this.tokenClient = tokenClient;
    }

    public void add(String cardToken, UUID ownerUserId, String pan, String cvv) {
        Card card = usableCard(cardToken, ownerUserId);
        // Un seul message : on ne dit pas lequel des deux est faux
        if (!cardHasher.hashPan(pan).equals(card.getPanHash())
                || !cardHasher.cvvMatches(pan, card.getExpiryMonth(), card.getExpiryYear(), cvv)) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Numero ou CVV incorrect");
        }
        String walletToken = tokenClient.tokenize(pan, card.getExpiryMonth(), card.getExpiryYear());
        cardRepository.saveWalletToken(card.getId(), walletToken);
        log.info("Carte ajoutée au téléphone : cardToken={}", cardToken);
    }

    public TokenClient.WalletCode newCode(String cardToken, UUID ownerUserId) {
        Card card = usableCard(cardToken, ownerUserId);
        if (card.getWalletToken() == null) {
            throw notInWallet();
        }
        return tokenClient.newCode(card.getWalletToken()).orElseThrow(WalletService::notInWallet);
    }

    /** Carte d'un autre client : 404, comme une carte inconnue. */
    private Card usableCard(String cardToken, UUID ownerUserId) {
        Card card = cardRepository.findByCardTokenAndOwner(cardToken, ownerUserId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Carte introuvable"));
        if (card.isVirtual()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Une carte virtuelle sert aux paiements en ligne");
        }
        if (card.getStatus() != CardStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La carte doit etre active");
        }
        return card;
    }

    private static ResponseStatusException notInWallet() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "Ajoutez d'abord cette carte au telephone");
    }
}
