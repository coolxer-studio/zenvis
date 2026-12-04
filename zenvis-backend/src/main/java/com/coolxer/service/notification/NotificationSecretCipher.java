package com.coolxer.service.notification;

import com.coolxer.commons.enums.ResultCodeEnum;
import com.coolxer.commons.exception.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * 通知渠道配置的 AES-GCM 加解密器。
 */
@Component
public class NotificationSecretCipher {

    private static final String ENVELOPE_PREFIX = "v1:";
    private static final int IV_LENGTH = 12;
    private static final int TAG_LENGTH_BITS = 128;
    private static final int KEY_LENGTH = 32;

    private final String secretKeyBase64;
    private final SecureRandom secureRandom = new SecureRandom();

    public NotificationSecretCipher(
            @Value("${app.notification.secret-key:}") String secretKeyBase64) {
        this.secretKeyBase64 = secretKeyBase64;
    }

    public String encrypt(String plaintext) {
        try {
            byte[] iv = new byte[IV_LENGTH];
            secureRandom.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key(), new GCMParameterSpec(TAG_LENGTH_BITS, iv));
            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            return ENVELOPE_PREFIX
                    + Base64.getEncoder().encodeToString(iv) + ":"
                    + Base64.getEncoder().encodeToString(encrypted);
        } catch (GeneralSecurityException e) {
            throw new ApiException(ResultCodeEnum.INNER_ERROR.getCode(), "通知配置加密失败");
        }
    }

    public String decrypt(String ciphertext) {
        if (ciphertext == null || !ciphertext.startsWith(ENVELOPE_PREFIX)) {
            throw new ApiException(ResultCodeEnum.INNER_ERROR.getCode(), "通知配置密文格式不正确");
        }
        String[] segments = ciphertext.substring(ENVELOPE_PREFIX.length()).split(":", -1);
        if (segments.length != 2) {
            throw new ApiException(ResultCodeEnum.INNER_ERROR.getCode(), "通知配置密文格式不正确");
        }
        try {
            byte[] iv = Base64.getDecoder().decode(segments[0]);
            byte[] encrypted = Base64.getDecoder().decode(segments[1]);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(TAG_LENGTH_BITS, iv));
            return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException | GeneralSecurityException e) {
            throw new ApiException(ResultCodeEnum.INNER_ERROR.getCode(), "通知配置解密失败，请检查通知密钥");
        }
    }

    private SecretKeySpec key() {
        if (secretKeyBase64 == null || secretKeyBase64.isBlank()) {
            throw new ApiException(ResultCodeEnum.INNER_ERROR.getCode(),
                    "未配置通知密钥 ZENVIS_NOTIFICATION_SECRET_KEY");
        }
        byte[] keyBytes;
        try {
            keyBytes = Base64.getDecoder().decode(secretKeyBase64.trim());
        } catch (IllegalArgumentException e) {
            throw new ApiException(ResultCodeEnum.INNER_ERROR.getCode(),
                    "通知密钥必须是 Base64 编码");
        }
        if (keyBytes.length != KEY_LENGTH) {
            throw new ApiException(ResultCodeEnum.INNER_ERROR.getCode(),
                    "通知密钥必须是 32 字节的 Base64 字符串");
        }
        return new SecretKeySpec(keyBytes, "AES");
    }
}
