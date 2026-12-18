package com.cartati.issuer.authorization;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * CFL-48 : configuration du support OTP.
 *
 * <p>Active la planification ({@code @EnableScheduling} en configuration Java, pas dans
 * {@code application.yml}) pour le balayage d'expiration, et expose une horloge UTC injectable
 * partagée par le traitement d'autorisation, la soumission OTP et le balayage (tests déterministes).
 */
@Configuration
@EnableScheduling
public class OtpSupportConfig {

    @Bean
    public Clock issuerClock() {
        return Clock.systemUTC();
    }
}
