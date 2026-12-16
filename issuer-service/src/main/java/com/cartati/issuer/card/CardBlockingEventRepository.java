
package com.cartati.issuer.card;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CardBlockingEventRepository
        extends JpaRepository<CardBlockingEvent, Long> {

    List<CardBlockingEvent> findAllByCardId(Long cardId);
}
