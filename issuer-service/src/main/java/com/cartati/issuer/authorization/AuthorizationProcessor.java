package com.cartati.issuer.authorization;

import com.cartati.issuer.account.Account;
import com.cartati.issuer.account.AccountRepository;
import com.cartati.issuer.account.AccountStatus;
import com.cartati.issuer.card.Card;
import com.cartati.issuer.card.CardHasher;
import com.cartati.issuer.card.CardRepository;
import com.cartati.issuer.card.CardStatus;
import com.cartati.issuer.card.CardType;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class AuthorizationProcessor {

    /** Outcomes qui tiennent une réservation et comptent dans les plafonds (CFL-48 : inclut l'attente OTP). */
    static final java.util.List<AuthorizationOutcome> LIMIT_COUNTING_OUTCOMES =
            java.util.List.of(AuthorizationOutcome.AUTHORIZED, AuthorizationOutcome.PENDING_OTP);

    private final AccountRepository accountRepository;
    private final CardRepository cardRepository;
    private final AuthorizationRecordRepository authorizationRecordRepository;
    private final CardHasher cardHasher;
    private final DeclineCodeMapper declineCodeMapper;
    private final OtpService otpService;
    private final AuthorizationCodeGenerator authorizationCodeGenerator;
    private final Clock clock;

    @Autowired
    public AuthorizationProcessor(
            AccountRepository accountRepository,
            CardRepository cardRepository,
            AuthorizationRecordRepository authorizationRecordRepository,
            CardHasher cardHasher,
            DeclineCodeMapper declineCodeMapper,
            OtpService otpService,
            AuthorizationCodeGenerator authorizationCodeGenerator,
            Clock clock) {
        this.accountRepository = accountRepository;
        this.cardRepository = cardRepository;
        this.authorizationRecordRepository = authorizationRecordRepository;
        this.cardHasher = cardHasher;
        this.declineCodeMapper = declineCodeMapper;
        this.otpService = otpService;
        this.authorizationCodeGenerator = authorizationCodeGenerator;
        this.clock = clock;
    }

    public AuthorizationResponse process(AuthorizationRequest request, String fingerprint) {
        Instant processedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
        BigDecimal amount = BigDecimal.valueOf(request.amountCents(), 2);
        AuthorizationRecord record = new AuthorizationRecord(
                request.transactionId(),
                fingerprint,
                amount,
                request.currency(),
                request.requestedAt(),
                processedAt,
                maskPan(request.pan()));
        authorizationRecordRepository.saveAndFlush(record);

        Optional<Card> cardResult = cardRepository.findByPanHashForUpdate(
                cardHasher.hashPan(request.pan()));
        if (cardResult.isEmpty()) {
            return refuse(record, request.transactionId(), AuthorizationRefusalReason.CARD_NOT_FOUND, null);
        }

        Card card = cardResult.orElseThrow();
        record.setMaskedPan(card.getMaskedPan());
        if (card.getStatus() == CardStatus.BLOCKED) {
            return refuse(record, request.transactionId(), AuthorizationRefusalReason.CARD_BLOCKED, card);
        }
        if (card.getStatus() == CardStatus.CANCELLED) {
            return refuse(record, request.transactionId(), AuthorizationRefusalReason.CARD_CANCELLED, card);
        }
        // CFL-53 : carte virtuelle temporaire expirée -> refus CARTE_EXPIREE, sans réservation (borne incluse).
        if (card.getStatus() == CardStatus.EXPIRED
                || isExpiredOrMismatched(card, request)
                || card.isVirtualExpired(processedAt)) {
            return refuse(record, request.transactionId(), AuthorizationRefusalReason.CARD_EXPIRED, card);
        }
        // CFL-53 : restriction facultative à un commerçant -> commerçant différent refusé (SUSPICION_FRAUDE).
        if (card.getMerchantRestriction() != null
                && !card.getMerchantRestriction().equals(request.merchantId())) {
            return refuse(record, request.transactionId(), AuthorizationRefusalReason.CONFIRMED_FRAUD, card);
        }
        // CVV : obligatoire en ECOMMERCE (vérifié dans AuthorizationService), vérifié s'il est fourni en POS
        if (request.cvv() != null && !cardHasher.cvvMatches(
                request.pan(), card.getExpiryMonth(), card.getExpiryYear(), request.cvv())) {
            return refuse(record, request.transactionId(), AuthorizationRefusalReason.CVV_INVALID, card);
        }
        // CFL-52 : prise en charge des cartes DEBIT et PREPAID
        if (card.getCardType() != CardType.DEBIT
                && card.getCardType() != CardType.PREPAID) {

            throw unmapped(request.transactionId(),
                    AuthorizationRefusalReason.CARD_FUNDING_MODEL_UNAVAILABLE);
        }
        Optional<Account> accountResult = accountRepository.findByIdForUpdate(card.getAccount().getId());
        if (accountResult.isEmpty() || accountResult.get().getStatus() != AccountStatus.ACTIVE) {
            return refuse(record, request.transactionId(), AuthorizationRefusalReason.ACCOUNT_INACTIVE, card);
        }
        Account account = accountResult.get();
        if (!account.getCurrency().equals(request.currency())) {
            throw unmapped(request.transactionId(), AuthorizationRefusalReason.ACCOUNT_CURRENCY_MISMATCH);
        }
        if (exceedsLimit(card, amount, processedAt) || exceedsVirtualEnvelope(card, amount)) {
            return refuse(record, request.transactionId(), AuthorizationRefusalReason.LIMIT_EXCEEDED, card);
        }

        // CFL-52 : réservation selon le modèle de financement
        if (card.isPrepaid()) {

            // Carte prépayée : utilisation exclusive du solde propre
            boolean reserved = card.tryReservePrepaid(amount);

            if (!reserved) {
                return refuse(
                        record,
                        request.transactionId(),
                        AuthorizationRefusalReason.INSUFFICIENT_FUNDS,
                        card);
            }

            cardRepository.save(card);

        } else {

            // CFL-47 : fonctionnement existant des cartes DEBIT
            BigDecimal availableBalance = account.getBalance()
                    .subtract(account.getReservedBalance());

            if (availableBalance.compareTo(amount) < 0) {
                return refuse(
                        record,
                        request.transactionId(),
                        AuthorizationRefusalReason.INSUFFICIENT_FUNDS,
                        card);
            }

            account.setReservedBalance(
                    account.getReservedBalance().add(amount));

            accountRepository.save(account);
        }

        if (request.channel() == AuthorizationChannel.ECOMMERCE) {
            // CFL-48 : paiement en ligne -> OTP requis. On passe EN_ATTENTE sans authorizationCode.
            // L'OTP en clair n'existe qu'ici, immédiatement chiffré ; il n'est jamais journalisé.
            String otp = otpService.generate();
            record.completeOtpPending(
                    otpService.encrypt(otp, request.transactionId()),
                    otpService.expiryFrom(processedAt),
                    card);
        } else {
            record.completeApproval(authorizationCodeGenerator.generate(), card);
        }
        authorizationRecordRepository.saveAndFlush(record);
        return record.toResponse();
    }

    /** Refuses an authorization that arrived after a reversal was committed for its transaction ID. */
    public AuthorizationResponse refuseAfterReversal(AuthorizationRequest request, String fingerprint) {
        Instant processedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
        AuthorizationRecord record = new AuthorizationRecord(
                request.transactionId(),
                fingerprint,
                BigDecimal.valueOf(request.amountCents(), 2),
                request.currency(),
                request.requestedAt(),
                processedAt,
                maskPan(request.pan()));
        String code = declineCodeMapper.codeFor(AuthorizationRefusalReason.BANK_UNAVAILABLE)
                .orElseThrow(() -> unmapped(request.transactionId(), AuthorizationRefusalReason.BANK_UNAVAILABLE));
        record.completeRefusal(code, "Authorization arrived after reversal", null);
        authorizationRecordRepository.saveAndFlush(record);
        return record.toResponse();
    }

    private AuthorizationResponse refuse(
            AuthorizationRecord record,
            java.util.UUID transactionId,
            AuthorizationRefusalReason reason,
            Card card) {
        String code = declineCodeMapper.codeFor(reason)
                .orElseThrow(() -> unmapped(transactionId, reason));
        record.completeRefusal(code, refusalMessage(reason), card);
        authorizationRecordRepository.saveAndFlush(record);
        return record.toResponse();
    }

    private boolean exceedsLimit(Card card, BigDecimal amount, Instant processedAt) {
        LocalDate today = processedAt.atZone(ZoneOffset.UTC).toLocalDate();
        BigDecimal dailyLimit = card.getDailyLimit();
        if (dailyLimit != null) {
            BigDecimal dailyConsumed = authorizationRecordRepository.sumAmountForCardAndOutcomesBetween(
                    card.getId(),
                    LIMIT_COUNTING_OUTCOMES,
                    today.atStartOfDay(ZoneOffset.UTC).toInstant(),
                    today.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant());
            if (dailyConsumed.add(amount).compareTo(dailyLimit) > 0) {
                return true;
            }
        }

        YearMonth currentMonth = YearMonth.from(today);
        BigDecimal monthlyLimit = card.getMonthlyLimit();
        if (monthlyLimit != null) {
            BigDecimal monthlyConsumed = authorizationRecordRepository.sumAmountForCardAndOutcomesBetween(
                    card.getId(),
                    LIMIT_COUNTING_OUTCOMES,
                    currentMonth.atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant(),
                    currentMonth.plusMonths(1).atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant());
            if (monthlyConsumed.add(amount).compareTo(monthlyLimit) > 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * CFL-53 : enveloppe cumulée d'une carte virtuelle. On somme sur toute la vie de la carte les
     * montants qui tiennent une réservation (AUTORISEE + EN_ATTENTE OTP, hors annulés) et on y ajoute
     * le montant demandé. Captures et remboursements ne changent pas l'outcome, donc ne restituent pas
     * le plafond ; un reversal (cancelledAt) le restitue. Sérialisé par le verrou carte déjà pris.
     */
    private boolean exceedsVirtualEnvelope(Card card, BigDecimal amount) {
        BigDecimal maxAmount = card.getMaxAmount();
        if (maxAmount == null) {
            return false;
        }
        BigDecimal consumed = authorizationRecordRepository.sumAmountForCardAndOutcomes(
                card.getId(), LIMIT_COUNTING_OUTCOMES);
        return consumed.add(amount).compareTo(maxAmount) > 0;
    }

    private boolean isExpiredOrMismatched(Card card, AuthorizationRequest request) {
        YearMonth cardExpiry = YearMonth.of(card.getExpiryYear(), card.getExpiryMonth());
        YearMonth requestExpiry = YearMonth.of(request.expiryYear(), request.expiryMonth());
        YearMonth currentMonth = YearMonth.now(clock.withZone(ZoneOffset.UTC));
        return !cardExpiry.equals(requestExpiry) || cardExpiry.isBefore(currentMonth);
    }

    private static UnmappedAuthorizationOutcomeException unmapped(
            java.util.UUID transactionId, AuthorizationRefusalReason reason) {
        return new UnmappedAuthorizationOutcomeException(transactionId, reason);
    }

    private static String refusalMessage(AuthorizationRefusalReason reason) {
        return switch (reason) {
            case CARD_BLOCKED -> "Card is blocked";
            case CARD_NOT_FOUND -> "Unknown card";
            case CARD_CANCELLED -> "Card is cancelled";
            case ACCOUNT_INACTIVE -> "Account is not active";
            case CVV_INVALID -> "Card verification failed";
            case CARD_EXPIRED -> "Card is expired";
            case INSUFFICIENT_FUNDS -> "Insufficient available funds";
            case LIMIT_EXCEEDED -> "Card payment limit exceeded";
            default -> "Authorization refused";
        };
    }

    private static String maskPan(String pan) {
        return pan.substring(0, 6) + "*".repeat(pan.length() - 10) + pan.substring(pan.length() - 4);
    }
}
