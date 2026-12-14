package com.cartati.issuer.card;

import com.cartati.issuer.account.Account;
import com.cartati.issuer.account.AccountRepository;
import com.cartati.issuer.account.AccountStatus;
import com.cartati.issuer.exception.AccountNotActiveException;
import com.cartati.issuer.exception.AccountNotFoundException;
import com.cartati.issuer.exception.InvalidLimitsException;
import com.cartati.issuer.exception.UnsupportedCardTypeException;
import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;


@Service
public class CardIssuanceService {

    private static final Logger log = LoggerFactory.getLogger(CardIssuanceService.class);
    private static final int MAX_PAN_ATTEMPTS = 5;

    private final AccountRepository accountRepository;
    private final CardRepository cardRepository;
    private final CardHasher cardHasher;
    private final CardIssuanceProperties properties;
    private final SecureRandom random = new SecureRandom();

    public CardIssuanceService(
            AccountRepository accountRepository,
            CardRepository cardRepository,
            CardHasher cardHasher,
            CardIssuanceProperties properties) {
        this.accountRepository = accountRepository;
        this.cardRepository = cardRepository;
        this.cardHasher = cardHasher;
        this.properties = properties;
    }


    @Transactional
    public IssuedCardResponse issueCard(IssueCardRequest request) {
        // 1. Règles qui ne demandent pas la base
        if (request.cardType() == CardType.PREPAID) {
            throw new UnsupportedCardTypeException(request.cardType());
        }
        BigDecimal dailyLimit = BigDecimal.valueOf(request.dailyLimitCents(), 2);
        BigDecimal monthlyLimit = BigDecimal.valueOf(request.monthlyLimitCents(), 2);
        if (dailyLimit.compareTo(monthlyLimit) > 0) {
            throw new InvalidLimitsException();
        }

        // 2. Le compte doit exister et être actif
        Account account = accountRepository.findByAccountNumber(request.accountNumber())
                .orElseThrow(() -> new AccountNotFoundException(request.accountNumber()));
        if (account.getStatus() != AccountStatus.ACTIVE) {
            throw new AccountNotActiveException(account.getAccountNumber(), account.getStatus());
        }

        // 3. Génération des données de la carte
        String pan = generateUniquePan();
        String cvv = generateCvv();
        String cardToken = UUID.randomUUID().toString();
        YearMonth expiry = YearMonth.now(ZoneOffset.UTC).plusYears(properties.validityYears());

        // 4. Persistance
        Card card = new Card(
                cardToken,
                maskPan(pan),
                expiry.getMonthValue(),
                expiry.getYear(),
                CardStatus.ACTIVE,
                request.cardType(),
                account);
        card.setPanHash(cardHasher.hashPan(pan));
        card.setCvvHash(cardHasher.hashCvv(cardToken, cvv));
        card.setDailyLimit(dailyLimit);
        card.setMonthlyLimit(monthlyLimit);
        cardRepository.save(card);

        // Log sans donnée sensible : token + PAN masqué + id du compte
        log.info("Carte émise : cardToken={} maskedPan={} accountId={}", cardToken, card.getMaskedPan(), account.getId());

        return new IssuedCardResponse(
                cardToken,
                pan,
                card.getMaskedPan(),
                cvv,
                expiry.getMonthValue(),
                expiry.getYear(),
                request.cardType(),
                CardStatus.ACTIVE,
                request.dailyLimitCents(),
                request.monthlyLimitCents(),
                account.getAccountNumber());
    }

    private String generateUniquePan() {
        for (int attempt = 0; attempt < MAX_PAN_ATTEMPTS; attempt++) {
            String pan = CardNumberGenerator.generatePan(properties.bin());
            if (!cardRepository.existsByPanHash(cardHasher.hashPan(pan))) {
                return pan;
            }
        }
        throw new IllegalStateException("Impossible de générer un PAN unique");
    }

    private String generateCvv() {
        return String.format("%03d", random.nextInt(1000));
    }

    private static String maskPan(String pan) {
        return "**** **** **** " + pan.substring(pan.length() - 4);
    }
}