package com.cartati.issuer.card;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CardNumberGeneratorTest {

    @Test
    void luhnCheckDigit_exempleConnu() {
        // Exemple classique : 7992739871 + clé 3 = 79927398713
        assertEquals(3, CardNumberGenerator.luhnCheckDigit("7992739871"));
    }

    @Test
    void isValid_numerosConnus() {
        assertTrue(CardNumberGenerator.isValid("4111111111111111"));   // numéro de test Visa
        assertFalse(CardNumberGenerator.isValid("4111111111111112"));  // mauvaise clé
        assertFalse(CardNumberGenerator.isValid("abcd"));
        assertFalse(CardNumberGenerator.isValid(null));
    }

    @Test
    void generatePan_aLeBinLaBonneLongueurEtUneCleDeLuhnValide() {
        for (int i = 0; i < 1000; i++) {
            String pan = CardNumberGenerator.generatePan("400000");
            assertEquals(16, pan.length());
            assertTrue(pan.startsWith("400000"));
            assertTrue(CardNumberGenerator.isValid(pan), "Luhn invalide pour " + pan);
        }
    }

    @Test
    void generatePan_refuseUnBinInvalide() {
        assertThrows(IllegalArgumentException.class, () -> CardNumberGenerator.generatePan("12"));
        assertThrows(IllegalArgumentException.class, () -> CardNumberGenerator.generatePan(null));
    }
}
