package com.cartati.issuer.cardholder;

import com.cartati.issuer.account.Account;
import com.cartati.issuer.account.AccountRepository;
import com.cartati.issuer.authorization.AuthorizationRecord;
import com.cartati.issuer.authorization.AuthorizationRecordRepository;
import com.cartati.issuer.card.Card;
import com.cartati.issuer.card.CardRepository;
import com.cartati.issuer.exception.AccountNotFoundException;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CardholderService {

    private static final int MAX_PAGE_SIZE = 100;

    private final AccountRepository accountRepository;
    private final CardRepository cardRepository;
    private final AuthorizationRecordRepository authorizationRecordRepository;

    public CardholderService(
            AccountRepository accountRepository,
            CardRepository cardRepository,
            AuthorizationRecordRepository authorizationRecordRepository) {
        this.accountRepository = accountRepository;
        this.cardRepository = cardRepository;
        this.authorizationRecordRepository = authorizationRecordRepository;
    }

    @Transactional(readOnly = true)
    public List<CardholderAccountResponse> accounts(UUID ownerUserId) {
        List<Account> accounts = accountRepository.findAllByOwnerUserId(ownerUserId);
        if (accounts.isEmpty()) {
            throw new AccountNotFoundException("owner=" + ownerUserId);
        }
        return accounts.stream()
                .map(this::toAccountResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<CardholderCardResponse> cards(UUID ownerUserId) {
        return cardRepository.findAllByOwnerUserId(ownerUserId).stream()
                .map(this::toCardResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public CardholderOperationPageResponse operations(UUID ownerUserId, Pageable pageable) {
        Sort sort = pageable.getSort().isSorted()
                ? pageable.getSort()
                : Sort.by(Sort.Direction.DESC, "respondedAt");
        int requestedSize = pageable.getPageSize();
        int size = requestedSize <= 0 ? 20 : Math.min(requestedSize, MAX_PAGE_SIZE);
        int page = Math.max(0, pageable.getPageNumber());

        Page<AuthorizationRecord> operations = authorizationRecordRepository.findOperationsByOwnerUserId(
                ownerUserId,
                PageRequest.of(page, size, sort));

        List<CardholderOperationResponse> content = operations.getContent().stream()
                .map(this::toOperationResponse)
                .toList();

        return new CardholderOperationPageResponse(
                content,
                operations.getNumber(),
                operations.getSize(),
                operations.getTotalElements(),
                operations.getTotalPages(),
                operations.isFirst(),
                operations.isLast());
    }

    private CardholderAccountResponse toAccountResponse(Account account) {
        return new CardholderAccountResponse(
                toCents(account.getBalance()),
                toCents(account.getReservedBalance()),
                account.getCurrency(),
                account.getStatus());
    }

    private CardholderCardResponse toCardResponse(Card card) {
        return new CardholderCardResponse(
                card.getCardToken(),
                card.getMaskedPan(),
                card.getExpiryMonth(),
                card.getExpiryYear(),
                card.getStatus(),
                card.getCardType(),
                toNullableCents(card.getDailyLimit()),
                toNullableCents(card.getMonthlyLimit()));
    }

    private CardholderOperationResponse toOperationResponse(AuthorizationRecord record) {
        return new CardholderOperationResponse(
                record.getTransactionId(),
                record.currentStatus(),
                record.getDeclineCode(),
                record.getAuthorizationCode(),
                record.getAmount().movePointRight(2).longValueExact(),
                record.getCurrency(),
                record.getMaskedPan(),
                record.getRequestedAt(),
                record.getRespondedAt(),
                record.capturedAmountCents(),
                record.refundedAmountCents());
    }

    private static Long toNullableCents(BigDecimal amount) {
        return amount == null ? null : toCents(amount);
    }

    private static long toCents(BigDecimal amount) {
        return amount.movePointRight(2).longValueExact();
    }
}
