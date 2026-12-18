package com.cartati.issuer.card;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CardRepository extends JpaRepository<Card, Long> {

    Optional<Card> findByCardToken(String cardToken);

    List<Card> findAllByAccount_Id(Long accountId);

    boolean existsByPanHash(String panHash);
     Optional<Card> findByPanHash(String panHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Card c WHERE c.cardToken = :cardToken")
    Optional<Card> findByCardTokenForUpdate(
            @Param("cardToken") String cardToken);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Card c WHERE c.panHash = :panHash")
    Optional<Card> findByPanHashForUpdate(
            @Param("panHash") String panHash);

    // CFL-48 : recontrôle de l'état de la carte sous verrou au moment de confirmer un OTP correct.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Card c WHERE c.id = :id")
    Optional<Card> findByIdForUpdate(@Param("id") Long id);
}
