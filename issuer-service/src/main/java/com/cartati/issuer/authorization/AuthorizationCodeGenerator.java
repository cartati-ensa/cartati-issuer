package com.cartati.issuer.authorization;

import java.security.SecureRandom;
import org.springframework.stereotype.Component;

/** Génère un code d'autorisation à 6 caractères alphanumériques (A-Z0-9), partagé CFL-47/CFL-48. */
@Component
public class AuthorizationCodeGenerator {

    private static final char[] CHARACTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789".toCharArray();

    private final SecureRandom secureRandom = new SecureRandom();

    public String generate() {
        char[] code = new char[6];
        for (int index = 0; index < code.length; index++) {
            code[index] = CHARACTERS[secureRandom.nextInt(CHARACTERS.length)];
        }
        return new String(code);
    }
}
