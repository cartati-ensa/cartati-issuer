package com.cartati.issuer.config;

import io.micrometer.common.KeyValue;
import io.micrometer.observation.ObservationFilter;
import io.micrometer.observation.ObservationPredicate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.observation.ClientRequestObservationContext;
import org.springframework.http.server.observation.ServerRequestObservationContext;

import java.util.regex.Pattern;

/** CFL-63 : retrouver un paiement dans Zipkin avec la recherche {@code tagQuery=transactionId=...}. */
@Configuration
public class TracingConfig {

    private static final String TRANSACTION_ID_HEADER = "X-Transaction-Id";
    private static final Pattern UUID_FORMAT = Pattern.compile("^[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}$");

    /**
     * Tag transactionId sur chaque requête HTTP reçue. « High cardinality » : il va dans les
     * traces mais pas dans les métriques, où chaque paiement créerait une nouvelle série.
     */
    @Bean
    public ObservationFilter transactionIdTag() {
        return context -> {
            if (context instanceof ServerRequestObservationContext server) {
                String transactionId = server.getCarrier().getHeader(TRANSACTION_ID_HEADER);
                if (transactionId != null && UUID_FORMAT.matcher(transactionId).matches()) {
                    context.addHighCardinalityKeyValue(KeyValue.of("transactionId", transactionId));
                }
            }
            return context;
        };
    }

    /** Sondes de santé (Docker) et appels à Eureka toutes les 30 s : ils noieraient les paiements dans Zipkin. */
    @Bean
    public ObservationPredicate ignoreTechnicalCalls() {
        return (name, context) -> {
            if (context instanceof ServerRequestObservationContext server) {
                return !server.getCarrier().getRequestURI().startsWith("/actuator");
            }
            if (context instanceof ClientRequestObservationContext client && client.getCarrier() != null) {
                return !client.getCarrier().getURI().getPath().startsWith("/eureka/");
            }
            return true;
        };
    }

    /**
     * L'URL va dans la trace : pour les comptes et les cartes, on garde le modèle de la route
     * ({@code /api/issuer/accounts/{accountNumber}}) à la place du vrai numéro.
     */
    @Bean
    public ObservationFilter hideAccountAndCardIdentifiers() {
        return context -> {
            if (context instanceof ServerRequestObservationContext server
                    && server.getCarrier().getRequestURI().startsWith("/api/issuer/")) {
                String route = server.getPathPattern() != null ? server.getPathPattern() : "/api/issuer/**";
                context.addHighCardinalityKeyValue(KeyValue.of("http.url", route));
            }
            return context;
        };
    }
}
