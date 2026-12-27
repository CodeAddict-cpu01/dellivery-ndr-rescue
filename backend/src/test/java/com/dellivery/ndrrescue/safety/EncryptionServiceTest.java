package com.dellivery.ndrrescue.safety;

import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

class EncryptionServiceTest {

    private EncryptionService createService() {

        byte[] key = new byte[32];

        new SecureRandom().nextBytes(key);

        return new EncryptionService(
                Base64.getEncoder().encodeToString(key)
        );
    }

    @Test
    void testEncryptionAndDecryption() {

        EncryptionService service = createService();

        String original = "synthetic-test-api-key";

        String encrypted = service.encrypt(original);

        assertNotEquals(original, encrypted);

        assertEquals(
                original,
                service.decrypt(encrypted)
        );

        System.out.println("Encryption round-trip PASSED");
    }

    @Test
    void testRandomIv() {

        EncryptionService service = createService();

        String original = "same-test-value";

        String first = service.encrypt(original);
        String second = service.encrypt(original);

        assertNotEquals(first, second);

        assertEquals(original, service.decrypt(first));
        assertEquals(original, service.decrypt(second));

        System.out.println("Random IV test PASSED");
    }

    @Test
    void testWrongKey() {

        EncryptionService first = createService();
        EncryptionService second = createService();

        String encrypted =
                first.encrypt("synthetic-secret");

        assertThrows(
                IllegalStateException.class,
                () -> second.decrypt(encrypted)
        );

        System.out.println("Wrong key rejection PASSED");
    }

    @Test
    void testTamperedCiphertext() {

        EncryptionService service = createService();

        String encrypted =
                service.encrypt("synthetic-secret");

        byte[] bytes =
                Base64.getDecoder().decode(encrypted);

        bytes[bytes.length - 1] ^= 1;

        String tampered =
                Base64.getEncoder().encodeToString(bytes);

        assertThrows(
                IllegalStateException.class,
                () -> service.decrypt(tampered)
        );

        System.out.println("Tamper detection PASSED");
    }
}