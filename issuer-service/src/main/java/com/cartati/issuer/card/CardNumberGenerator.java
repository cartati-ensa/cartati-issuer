package com.cartati.issuer.card;

import java.security.SecureRandom;

/** Génération et validation de numéros de carte (algorithme de Luhn). */
public final class CardNumberGenerator {

    private static final SecureRandom RANDOM = new SecureRandom();

    private CardNumberGenerator() {
    }

    /** PAN de 16 chiffres : BIN (6) + 9 chiffres aléatoires + clé de Luhn. */
    public static String generatePan(String bin) {
        if (bin == null || !bin.matches("\\d{6}")) {
            throw new IllegalArgumentException("BIN invalide : 6 chiffres attendus");
        }
        StringBuilder sb = new StringBuilder(bin);
        for (int i = 0; i < 9; i++) {
            sb.append(RANDOM.nextInt(10));
        }
        sb.append(luhnCheckDigit(sb.toString()));
        return sb.toString();
    }

    /** Chiffre de contrôle à ajouter à la fin de {@code partial}. */
    static int luhnCheckDigit(String partial) {
        int sum = 0;
        boolean doubleIt = true; // le chiffre le plus à droite du partiel est doublé
        for (int i = partial.length() - 1; i >= 0; i--) {
            int d = partial.charAt(i) - '0';
            if (doubleIt) {
                d *= 2;
                if (d > 9) {
                    d -= 9;
                }
            }
            sum += d;
            doubleIt = !doubleIt;
        }
        return (10 - (sum % 10)) % 10;
    }

    /** Vérifie un numéro complet (clé de Luhn comprise). */
    public static boolean isValid(String pan) {
        if (pan == null || !pan.matches("\\d{13,19}")) {
            return false;
        }
        int sum = 0;
        boolean doubleIt = false;
        for (int i = pan.length() - 1; i >= 0; i--) {
            int d = pan.charAt(i) - '0';
            if (doubleIt) {
                d *= 2;
                if (d > 9) {
                    d -= 9;
                }
            }
            sum += d;
            doubleIt = !doubleIt;
        }
        return sum % 10 == 0;
    }
}