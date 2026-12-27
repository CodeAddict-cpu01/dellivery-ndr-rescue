package com.dellivery.ndrrescue.safety;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

@Service
public class EncryptionService {

    private static final String ALGORITHM = "AES/GCM/NoPadding";

    private static final int IV_LENGTH = 12;
    private static final int TAG_LENGTH = 128;

    private final SecretKeySpec secretKey;

    private final SecureRandom secureRandom =
            new SecureRandom();

    public EncryptionService(
            @Value("${security.encryption-key}")
            String encodedKey
    ) {

        byte[] decodedKey =
                Base64.getDecoder().decode(encodedKey);

        if (decodedKey.length != 32) {
            throw new IllegalArgumentException(
                    "Encryption key must be 256 bits"
            );
        }

        this.secretKey =
                new SecretKeySpec(decodedKey, "AES");
    }

    public String encrypt(String plaintext) {

        if (plaintext == null) {
            return null;
        }

        try {

            byte[] iv = new byte[IV_LENGTH];

            secureRandom.nextBytes(iv);

            Cipher cipher =
                    Cipher.getInstance(ALGORITHM);

            cipher.init(
                    Cipher.ENCRYPT_MODE,
                    secretKey,
                    new GCMParameterSpec(TAG_LENGTH, iv)
            );

            byte[] encrypted = cipher.doFinal(
                    plaintext.getBytes(
                            StandardCharsets.UTF_8
                    )
            );

            byte[] combined = ByteBuffer
                    .allocate(iv.length + encrypted.length)
                    .put(iv)
                    .put(encrypted)
                    .array();

            return Base64.getEncoder()
                    .encodeToString(combined);

        } catch (Exception e) {

            throw new IllegalStateException(
                    "Encryption failed"
            );
        }
    }

    public String decrypt(String ciphertext) {

        if (ciphertext == null) {
            return null;
        }

        try {

            byte[] combined = Base64.getDecoder()
                    .decode(ciphertext);

            if (combined.length < IV_LENGTH + 16) {
                throw new IllegalArgumentException(
                        "Invalid encrypted payload"
                );
            }

            ByteBuffer buffer =
                    ByteBuffer.wrap(combined);

            byte[] iv = new byte[IV_LENGTH];

            buffer.get(iv);

            byte[] encrypted =
                    new byte[buffer.remaining()];

            buffer.get(encrypted);

            Cipher cipher =
                    Cipher.getInstance(ALGORITHM);

            cipher.init(
                    Cipher.DECRYPT_MODE,
                    secretKey,
                    new GCMParameterSpec(TAG_LENGTH, iv)
            );

            byte[] decrypted =
                    cipher.doFinal(encrypted);

            return new String(
                    decrypted,
                    StandardCharsets.UTF_8
            );

        } catch (Exception e) {

            throw new IllegalStateException(
                    "Decryption failed"
            );
        }
    }
}