
package com.cartati.issuer.card;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "card_blocking_events")
public class CardBlockingEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "card_id", nullable = false)
    private Long cardId;

    @Column(name = "actor_id", nullable = false)
    private UUID actorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "previous_status", nullable = false, length = 16)
    private CardStatus previousStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "new_status", nullable = false, length = 16)
    private CardStatus newStatus;

    @Column(nullable = false, length = 32)
    private String reason;

    @Column(name = "blocked_at", nullable = false)
    private Instant blockedAt;

    protected CardBlockingEvent() {
    }

    public CardBlockingEvent(Long cardId, UUID actorId,
                             CardStatus previousStatus,
                             CardStatus newStatus,
                             String reason, Instant blockedAt) {
        this.cardId = cardId;
        this.actorId = actorId;
        this.previousStatus = previousStatus;
        this.newStatus = newStatus;
        this.reason = reason;
        this.blockedAt = blockedAt;
    }

    public Long getId() {
        return id;
    }

    public Long getCardId() {
        return cardId;
    }

    public UUID getActorId() {
        return actorId;
    }

    public CardStatus getPreviousStatus() {
        return previousStatus;
    }

    public CardStatus getNewStatus() {
        return newStatus;
    }

    public String getReason() {
        return reason;
    }

    public Instant getBlockedAt() {
        return blockedAt;
    }
}
