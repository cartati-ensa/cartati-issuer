package com.cartati.issuer.card;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CardRepository extends JpaRepository<Card, Long> {

    Optional<Card> findByCardToken(String cardToken);

    List<Card> findAllByAccount_Id(Long accountId);

    boolean existsByPanHash(String panHash);
     Optional<Card> findByPanHash(String panHash);
}
