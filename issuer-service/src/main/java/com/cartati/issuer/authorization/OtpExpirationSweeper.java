package com.cartati.issuer.authorization;

import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * CFL-48 : libère les paiements en ligne abandonnés dont l'OTP a expiré, <b>sans</b> nouvelle requête
 * du porteur. Travaille par lots bornés ; chaque transaction est traitée dans sa propre transaction
 * avec une revérification d'état sous verrou (voir {@link AuthorizationService#expireDueOtp}).
 */
@Component
public class OtpExpirationSweeper {

    private static final Logger log = LoggerFactory.getLogger(OtpExpirationSweeper.class);
    private static final int BATCH_SIZE = 100;

    private final AuthorizationRecordRepository recordRepository;
    private final AuthorizationService authorizationService;
    private final Clock clock;

    public OtpExpirationSweeper(
            AuthorizationRecordRepository recordRepository,
            AuthorizationService authorizationService,
            Clock clock) {
        this.recordRepository = recordRepository;
        this.authorizationService = authorizationService;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${cartati.issuer.otp.sweep-interval-ms:60000}")
    public void releaseExpiredOtp() {
        List<UUID> due = recordRepository.findExpiredPendingOtp(clock.instant(), PageRequest.of(0, BATCH_SIZE));
        for (UUID transactionId : due) {
            try {
                authorizationService.expireDueOtp(transactionId);
            } catch (RuntimeException exception) {
                // on isole chaque échec pour ne pas bloquer le reste du lot ; jamais d'OTP dans le log
                log.warn("OTP expiry sweep failed for transactionId={}", transactionId, exception);
            }
        }
    }
}
