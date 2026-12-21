package com.cartati.issuer.card;

import com.cartati.issuer.account.Account;
import com.cartati.issuer.account.AccountRepository;
import com.cartati.issuer.account.AccountStatus;
import com.cartati.issuer.exception.AccountNotActiveException;
import com.cartati.issuer.exception.AccountNotFoundException;
import com.cartati.issuer.exception.VirtualCardCurrencyException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * CFL-53 : création d'une carte virtuelle temporaire par le porteur (rôle CLIENT).
 *
 * <p>Variante retenue : durée courte configurable (défaut 2 h), pas d'usage unique. La carte est liée
 * à un compte MAD existant <b>appartenant au porteur authentifié</b> ; elle n'a pas de solde propre et
 * ne crée aucune réservation à la création. PAN/CVV/expiration technique sont produits par les
 * mécanismes d'émission existants ({@link CardHasher}, {@link CardNumberGenerator}).
 */
@Service
public class VirtualCardService {

    private static final Logger log = LoggerFactory.getLogger(VirtualCardService.class);
    private static final int MAX_PAN_ATTEMPTS = 5;

    private final AccountRepository accountRepository;
    private final CardRepository cardRepository;
    private final CardHasher cardHasher;
    private final CardIssuanceProperties issuanceProperties;
    private final VirtualCardProperties virtualCardProperties;
    private final Clock clock;

    public VirtualCardService(
            AccountRepository accountRepository,
            CardRepository cardRepository,
            CardHasher cardHasher,
            CardIssuanceProperties issuanceProperties,
            VirtualCardProperties virtualCardProperties,
            Clock clock) {
        this.accountRepository = accountRepository;
        this.cardRepository = cardRepository;
        this.cardHasher = cardHasher;
        this.issuanceProperties = issuanceProperties;
        this.virtualCardProperties = virtualCardProperties;
        this.clock = clock;
    }

    @Transactional
    public VirtualCardResponse create(CreateVirtualCardRequest request, UUID ownerUserId) {
        Account account = accountRepository.findByAccountNumber(request.accountNumber())
                .orElseThrow(() -> new AccountNotFoundException(request.accountNumber()));

        // Contrôle de propriété serveur : un porteur ne crée une carte que sur son propre compte.
        // Un compte appartenant à autrui est masqué en 404, pour ne pas révéler son existence (cohérent CFL-51).
        if (account.getOwnerUserId() == null || !account.getOwnerUserId().equals(ownerUserId)) {
            throw new AccountNotFoundException(request.accountNumber());
        }
        if (account.getStatus() != AccountStatus.ACTIVE) {
            throw new AccountNotActiveException(account.getAccountNumber(), account.getStatus());
        }
        if (!"MAD".equals(account.getCurrency())) {
            throw new VirtualCardCurrencyException(account.getAccountNumber(), account.getCurrency());
        }

        String pan = generateUniquePan();
        String cardToken = UUID.randomUUID().toString();
        YearMonth expiry = YearMonth.now(clock.withZone(ZoneOffset.UTC)).plusYears(issuanceProperties.validityYears());
        // CVV recalculable (jamais stocké), retourné une seule fois.
        String cvv = cardHasher.deriveCvv(pan, expiry.getMonthValue(), expiry.getYear());
        Instant virtualExpiresAt = clock.instant().plus(virtualCardProperties.validity());

        Card card = new Card(
                cardToken,
                maskPan(pan),
                expiry.getMonthValue(),
                expiry.getYear(),
                CardStatus.ACTIVE,
                // Financement inchangé : une carte virtuelle débite le compte lié comme une carte DEBIT.
                CardType.DEBIT,
                account);
        card.setPanHash(cardHasher.hashPan(pan));
        card.setMaxAmount(BigDecimal.valueOf(request.maxAmountCents(), 2));
        card.setVirtualExpiresAt(virtualExpiresAt);
        if (request.merchantId() != null && !request.merchantId().isBlank()) {
            card.setMerchantRestriction(request.merchantId());
        }
        cardRepository.save(card);
        // Aucun mouvement ni réservation sur le compte : la carte virtuelle n'a pas de solde propre.

        log.info(
                "Carte virtuelle émise : cardToken={} maskedPan={} accountId={} expiresAt={}",
                cardToken, card.getMaskedPan(), account.getId(), virtualExpiresAt);

        return new VirtualCardResponse(
                cardToken,
                pan,
                card.getMaskedPan(),
                cvv,
                expiry.getMonthValue(),
                expiry.getYear(),
                request.maxAmountCents(),
                card.getMerchantRestriction(),
                virtualExpiresAt,
                account.getAccountNumber());
    }

    private String generateUniquePan() {
        for (int attempt = 0; attempt < MAX_PAN_ATTEMPTS; attempt++) {
            String pan = CardNumberGenerator.generatePan(issuanceProperties.bin());
            if (!cardRepository.existsByPanHash(cardHasher.hashPan(pan))) {
                return pan;
            }
        }
        throw new IllegalStateException("Impossible de générer un PAN unique");
    }

    /** Même masque que l'émission ordinaire : 6 premiers + 4 derniers chiffres. */
    private static String maskPan(String pan) {
        return pan.substring(0, 6) + "*".repeat(pan.length() - 10) + pan.substring(pan.length() - 4);
    }
}
