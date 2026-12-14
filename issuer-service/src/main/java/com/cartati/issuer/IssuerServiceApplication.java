package com.cartati.issuer;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/** Émetteur : comptes, cartes (classique/prépayée/virtuelle), autorisation, OTP, reversal, capture, réconciliation. */
@SpringBootApplication
@ConfigurationPropertiesScan
public class IssuerServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(IssuerServiceApplication.class, args);
    }
}
