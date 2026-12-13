package com.campus.qa.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * 供应商 API Key 加解密与脱敏服务（AES-256-GCM）。
 *
 * 落库格式：v1:<Base64(12-byte IV || ciphertext || 16-byte GCM tag)>
 */
@Service
public class ApiKeyCryptoService {

    private static final String PREFIX = "v1:";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int IV_LENGTH = 12;
    private static final int TAG_BITS = 128;

    private final SecretKeySpec secretKey;
    private final SecureRandom random = new SecureRandom();

    public ApiKeyCryptoService(
            @Value("${app.provider.encryption-key:${jwt.secret:campus-qa-provider-aes256-fallback-key}}") String rawSecret) {
        String material = (rawSecret == null || rawSecret.isBlank())
                ? "campus-qa-provider-aes256-fallback-key"
                : rawSecret;
        this.secretKey = new SecretKeySpec(sha256(material), "AES");
    }

    public String encrypt(String plainText) {
        if (plainText == null || plainText.isBlank()) {
            return null;
        }
        String trimmed = plainText.trim();
        try {
            byte[] iv = new byte[IV_LENGTH];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, new GCMParameterSpec(TAG_BITS, iv));
            byte[] cipherBytes = cipher.doFinal(trimmed.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[iv.length + cipherBytes.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(cipherBytes, 0, combined, iv.length, cipherBytes.length);
            return PREFIX + Base64.getEncoder().encodeToString(combined);
        } catch (Exception e) {
            throw new IllegalStateException("API Key 加密失败", e);
        }
    }

    public String decrypt(String encrypted) {
        if (encrypted == null || encrypted.isBlank()) {
            return "";
        }
        if (!encrypted.startsWith(PREFIX)) {
            throw new IllegalStateException("API Key 密文格式无效");
        }
        try {
            byte[] combined = Base64.getDecoder().decode(encrypted.substring(PREFIX.length()));
            if (combined.length <= IV_LENGTH + 16) {
                throw new IllegalStateException("API Key 密文已损坏");
            }
            byte[] iv = new byte[IV_LENGTH];
            byte[] cipherBytes = new byte[combined.length - IV_LENGTH];
            System.arraycopy(combined, 0, iv, 0, IV_LENGTH);
            System.arraycopy(combined, IV_LENGTH, cipherBytes, 0, cipherBytes.length);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, secretKey, new GCMParameterSpec(TAG_BITS, iv));
            byte[] plain = cipher.doFinal(cipherBytes);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("API Key 解密失败，请检查加密密钥配置", e);
        }
    }

    /**
     * 生成脱敏掩码（如 sk-a1b2****c3d4），仅用于前端展示，不可逆。
     */
    public String mask(String plainText) {
        if (plainText == null || plainText.isBlank()) {
            return "";
        }
        String s = plainText.trim();
        int len = s.length();
        if (len <= 4) {
            return "****";
        }
        if (len <= 8) {
            return s.substring(0, 2) + "****" + s.substring(len - 2);
        }
        int prefixLen = (s.startsWith("sk-") && len >= 11) ? 7 : 4;
        return s.substring(0, prefixLen) + "****" + s.substring(len - 4);
    }

    private static byte[] sha256(String input) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 算法不可用", e);
        }
    }
}
