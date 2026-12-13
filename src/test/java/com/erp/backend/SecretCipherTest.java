package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import com.erp.backend.services.SecretCipher;

class SecretCipherTest {

    private final SecretCipher cipher = new SecretCipher("testiavain-joka-on-vahintaan-32-merkkia-pitka", true);

    @Test
    void roundTripsAndNeverStoresThePlaintext() {
        String stored = cipher.encrypt("api-avain-123", 7L);
        assertThat(stored).startsWith("v1:").doesNotContain("api-avain-123");
        assertThat(cipher.decrypt(stored, 7L)).isEqualTo("api-avain-123");
        assertThat(cipher.encrypt("api-avain-123", 7L)).isNotEqualTo(stored);
    }

    @Test
    void aSecretCopiedToAnotherCompanyDoesNotDecrypt() {
        String stored = cipher.encrypt("api-avain-123", 7L);
        assertThatThrownBy(() -> cipher.decrypt(stored, 8L)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void anotherKeyOrADamagedValueDoesNotDecrypt() {
        String stored = cipher.encrypt("api-avain-123", 7L);
        SecretCipher other = new SecretCipher("toinen-avain-joka-on-myos-32-merkkia-pitka", true);
        assertThatThrownBy(() -> other.decrypt(stored, 7L)).isInstanceOf(IllegalStateException.class);
        String damaged = stored.substring(0, stored.length() - 4) + "AAAA";
        assertThatThrownBy(() -> cipher.decrypt(damaged, 7L)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void productionRefusesToStartWithoutAKey() {
        assertThatThrownBy(() -> new SecretCipher("", true)).hasMessageContaining("APP_SECRET_KEY");
        assertThatThrownBy(() -> new SecretCipher("liian-lyhyt", false)).hasMessageContaining("32");
    }
}
