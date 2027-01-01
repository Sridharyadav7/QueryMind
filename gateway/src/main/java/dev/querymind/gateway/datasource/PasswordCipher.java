package dev.querymind.gateway.datasource;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import dev.querymind.gateway.GatewayProperties;
import org.springframework.stereotype.Component;

/**
 * Encrypts database passwords with AES-256-GCM. Each one is tied to its data source, so an
 * encrypted password copied to another row won't decrypt.
 */
@Component
public class PasswordCipher {

    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public PasswordCipher(GatewayProperties properties) {
        byte[] bytes = Base64.getDecoder().decode(properties.masterKey());
        if (bytes.length != 32) {
            throw new IllegalStateException("The master key must be 32 bytes, in base64.");
        }
        key = new SecretKeySpec(bytes, "AES");
    }

    public byte[] encrypt(String password, String dataSourceId) {
        byte[] nonce = new byte[NONCE_BYTES];
        random.nextBytes(nonce);
        byte[] sealed = run(Cipher.ENCRYPT_MODE, nonce, dataSourceId,
                password.getBytes(StandardCharsets.UTF_8));
        byte[] out = Arrays.copyOf(nonce, NONCE_BYTES + sealed.length);
        System.arraycopy(sealed, 0, out, NONCE_BYTES, sealed.length);
        return out;
    }

    public String decrypt(byte[] stored, String dataSourceId) {
        return new String(run(Cipher.DECRYPT_MODE, Arrays.copyOf(stored, NONCE_BYTES), dataSourceId,
                Arrays.copyOfRange(stored, NONCE_BYTES, stored.length)), StandardCharsets.UTF_8);
    }

    private byte[] run(int mode, byte[] nonce, String dataSourceId, byte[] input) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode, key, new GCMParameterSpec(TAG_BITS, nonce));
            cipher.updateAAD(dataSourceId.getBytes(StandardCharsets.UTF_8));
            return cipher.doFinal(input);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(
                    "Can't process the password for " + dataSourceId + ". Has the master key changed?", e);
        }
    }
}
