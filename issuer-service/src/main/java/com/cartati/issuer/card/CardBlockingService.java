
package com.cartati.issuer.card;

import java.time.Instant;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class CardBlockingService {

    private final CardRepository cardRepository;
    private final CardBlockingEventRepository eventRepository;

    public CardBlockingService(
            CardRepository cardRepository,
            CardBlockingEventRepository eventRepository) {
        this.cardRepository = cardRepository;
        this.eventRepository = eventRepository;
    }

    @Transactional
    public CardStatus blockForLoss(
            String cardToken, UUID authenticatedUserId) {

        if (authenticatedUserId == null) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Utilisateur non authentifié");
        }

        Card card = cardRepository
                .findByCardTokenForUpdate(cardToken)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Carte introuvable"));

        // Vérification du propriétaire
        if (!authenticatedUserId.equals(
                card.getAccount().getOwnerUserId())) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Carte introuvable");
        }

        // Une carte déjà bloquée reste bloquée
        if (card.getStatus() == CardStatus.BLOCKED) {
            return CardStatus.BLOCKED;
        }

        if (card.getStatus() != CardStatus.ACTIVE) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Seule une carte active peut être bloquée");
        }

        CardStatus previousStatus = card.getStatus();

        // Blocage de la carte
        card.blockForLoss();
        cardRepository.save(card);

        // Traçabilité de l'opposition
        CardBlockingEvent event = new CardBlockingEvent(
                card.getId(),
                authenticatedUserId,
                previousStatus,
                CardStatus.BLOCKED,
                "LOSS",
                Instant.now()
        );

        eventRepository.save(event);

        return card.getStatus();
    }
}
