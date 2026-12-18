package com.cartati.issuer.authorization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class OtpCipherTest {

    private static final String KEY_32_BYTES_B64 = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

    private static OtpCipher cipher(String keyBase64) {
        OtpProperties properties = new OtpProperties();
        properties.setEncryptionKey(keyBase64);
        return new OtpCipher(properties);
    }

    @Test
    void encryptsAndDecryptsRoundTrip() {
        OtpCipher cipher = cipher(KEY_32_BYTES_B64);
        UUID transactionId = UUID.randomUUID();

        String stored = cipher.encrypt("048213", transactionId);
        assertThat(stored).doesNotContain("048213");
        assertThat(cipher.decrypt(stored, transactionId)).isEqualTo("048213");
    }

    @Test
    void usesFreshIvSoSameOtpYieldsDifferentCiphertext() {
        OtpCipher cipher = cipher(KEY_32_BYTES_B64);
        UUID transactionId = UUID.randomUUID();
        assertThat(cipher.encrypt("000123", transactionId))
                .isNotEqualTo(cipher.encrypt("000123", transactionId));
    }

    @Test
    void decryptionFailsForDifferentTransaction() {
        OtpCipher cipher = cipher(KEY_32_BYTES_B64);
        String stored = cipher.encrypt("482913", UUID.randomUUID());
        assertThatThrownBy(() -> cipher.decrypt(stored, UUID.randomUUID()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsKeyNotDecodingToThirtyTwoBytes() {
        assertThatThrownBy(() -> cipher("c2hvcnQ=")) // "short" -> 5 octets
                .isInstanceOf(IllegalStateException.class);
    }
}
