
package com.cartati.issuer.card;

import com.cartati.issuer.account.Account;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CardBlockingServiceTest {

    private CardRepository cardRepository;
    private CardBlockingEventRepository eventRepository;
    private CardBlockingService service;

    private Card card;
    private Account account;
    private UUID userId;

    private static final String TOKEN = "TEST_CARD_TOKEN";

    @BeforeEach
    void setUp() {
        cardRepository = mock(CardRepository.class);
        eventRepository = mock(CardBlockingEventRepository.class);

        service = new CardBlockingService(
                cardRepository, eventRepository);

        card = mock(Card.class);
        account = mock(Account.class);
        userId = UUID.randomUUID();
    }

    private void prepareCard(UUID ownerId) {
        when(cardRepository.findByCardTokenForUpdate(TOKEN))
                .thenReturn(Optional.of(card));

        when(card.getAccount()).thenReturn(account);
        when(account.getOwnerUserId()).thenReturn(ownerId);
    }

    @Test
    void shouldBlockActiveCardAndCreateAudit() {

        prepareCard(userId);

        when(card.getId()).thenReturn(1L);

        when(card.getStatus()).thenReturn(
                CardStatus.ACTIVE,
                CardStatus.ACTIVE,
                CardStatus.ACTIVE,
                CardStatus.BLOCKED);

        CardStatus result = service.blockForLoss(TOKEN, userId);

        assertEquals(CardStatus.BLOCKED, result);

        verify(card).blockForLoss();
        verify(cardRepository).save(card);

        ArgumentCaptor<CardBlockingEvent> captor =
                ArgumentCaptor.forClass(CardBlockingEvent.class);

        verify(eventRepository).save(captor.capture());

        CardBlockingEvent event = captor.getValue();

        assertEquals(userId, event.getActorId());
        assertEquals(CardStatus.ACTIVE, event.getPreviousStatus());
        assertEquals(CardStatus.BLOCKED, event.getNewStatus());
        assertEquals("LOSS", event.getReason());
    }

    @Test
    void shouldNotCreateDuplicateAudit() {

        prepareCard(userId);

        when(card.getStatus()).thenReturn(CardStatus.BLOCKED);

        assertEquals(CardStatus.BLOCKED,
                service.blockForLoss(TOKEN, userId));

        verify(card, never()).blockForLoss();
        verify(eventRepository, never()).save(any());
    }

    @Test
    void shouldRejectCardOwnedByAnotherUser() {

        prepareCard(UUID.randomUUID());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.blockForLoss(TOKEN, userId));

        assertEquals(404, exception.getStatusCode().value());

        verify(card, never()).blockForLoss();
        verify(eventRepository, never()).save(any());
    }

    @Test
    void shouldRejectUnknownCard() {

        when(cardRepository.findByCardTokenForUpdate(TOKEN))
                .thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.blockForLoss(TOKEN, userId));

        assertEquals(404, exception.getStatusCode().value());

        verify(eventRepository, never()).save(any());
    }

    @Test
    void shouldRejectExpiredCard() {

        prepareCard(userId);

        when(card.getStatus()).thenReturn(CardStatus.EXPIRED);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.blockForLoss(TOKEN, userId));

        assertEquals(409, exception.getStatusCode().value());

        verify(card, never()).blockForLoss();
        verify(eventRepository, never()).save(any());
    }

    @Test
    void shouldRejectUnauthenticatedUser() {

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.blockForLoss(TOKEN, null));

        assertEquals(401, exception.getStatusCode().value());

        verifyNoInteractions(cardRepository, eventRepository);
    }

    /** CFL-72 : le personnel n'est pas propriétaire de la carte ; la trace garde qui a bloqué, et où. */
    @Test
    void agencyBlocksAnyCardAndLeavesItsOwnTrace() {
        UUID staffId = UUID.randomUUID();
        when(cardRepository.findByCardTokenForUpdate(TOKEN)).thenReturn(Optional.of(card));
        when(card.getId()).thenReturn(1L);
        when(card.getStatus()).thenReturn(
                CardStatus.ACTIVE, CardStatus.ACTIVE, CardStatus.ACTIVE, CardStatus.BLOCKED);

        assertEquals(CardStatus.BLOCKED, service.blockAtAgency(TOKEN, staffId));

        verify(card).blockForLoss();
        ArgumentCaptor<CardBlockingEvent> captor = ArgumentCaptor.forClass(CardBlockingEvent.class);
        verify(eventRepository).save(captor.capture());
        assertEquals(staffId, captor.getValue().getActorId());
        assertEquals("LOSS_REPORTED_AT_AGENCY", captor.getValue().getReason());
    }
}
