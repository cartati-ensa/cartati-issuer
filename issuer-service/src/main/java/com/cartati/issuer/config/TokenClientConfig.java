package com.cartati.issuer.config;

import java.io.IOException;
import java.time.Duration;
import org.springframework.boot.autoconfigure.web.client.RestClientBuilderConfigurer;
import org.springframework.boot.web.client.ClientHttpRequestFactories;
import org.springframework.boot.web.client.ClientHttpRequestFactorySettings;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/** CFL-55 : appels à token-service (équipe B), trouvé par Eureka. */
@Configuration
public class TokenClientConfig {

    /** Le client attend devant son téléphone : au plus 1 s pour se connecter et 3 s pour la réponse. */
    @Bean
    @LoadBalanced
    public RestClient.Builder tokenRestClientBuilder(RestClientBuilderConfigurer configurer) {
        return configurer.configure(RestClient.builder())
                .requestFactory(ClientHttpRequestFactories.get(ClientHttpRequestFactorySettings.DEFAULTS
                        .withConnectTimeout(Duration.ofSeconds(1))
                        .withReadTimeout(Duration.ofSeconds(3))))
                .requestInterceptor((request, body, execution) -> {
                    try {
                        return execution.execute(request, body);
                    } catch (IllegalArgumentException | IllegalStateException noInstance) {
                        // Absent d'Eureka : c'est une panne (503), pas une demande invalide
                        throw new IOException("Aucune instance disponible pour " + request.getURI().getHost(),
                                noInstance);
                    }
                });
    }
}
