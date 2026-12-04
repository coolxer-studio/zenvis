package com.coolxer.service.notification;

import com.coolxer.commons.exception.ApiException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NotificationSecretCipherTest {

    private static final String KEY = Base64.getEncoder()
            .encodeToString("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));

    @Test
    void encryptsAndDecryptsWithUniqueIv() {
        NotificationSecretCipher cipher = new NotificationSecretCipher(KEY);

        String first = cipher.encrypt("{\"password\":\"secret\"}");
        String second = cipher.encrypt("{\"password\":\"secret\"}");

        assertThat(first).startsWith("v1:").isNotEqualTo(second);
        assertThat(cipher.decrypt(first)).isEqualTo("{\"password\":\"secret\"}");
        assertThat(cipher.decrypt(second)).isEqualTo("{\"password\":\"secret\"}");
    }

    @Test
    void detectsTamperedCiphertext() {
        NotificationSecretCipher cipher = new NotificationSecretCipher(KEY);
        String encrypted = cipher.encrypt("payload");
        char replacement = encrypted.endsWith("A") ? 'B' : 'A';
        String tampered = encrypted.substring(0, encrypted.length() - 1) + replacement;

        assertThatThrownBy(() -> cipher.decrypt(tampered))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("解密失败");
    }

    @Test
    void rejectsMissingOrInvalidKey() {
        assertThatThrownBy(() -> new NotificationSecretCipher("").encrypt("value"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("ZENVIS_NOTIFICATION_SECRET_KEY");

        String shortKey = Base64.getEncoder().encodeToString("short".getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(() -> new NotificationSecretCipher(shortKey).encrypt("value"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("32 字节");
    }

    @Test
    void rejectsMalformedEnvelope() {
        NotificationSecretCipher cipher = new NotificationSecretCipher(KEY);

        assertThatThrownBy(() -> cipher.decrypt("plain-text"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("密文格式");
    }
}
