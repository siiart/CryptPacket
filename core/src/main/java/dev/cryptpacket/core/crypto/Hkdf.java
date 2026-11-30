package dev.cryptpacket.core.crypto;

import java.security.GeneralSecurityException;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** HMAC-SHA256 and the two-output HKDF construction defined by the Noise specification. */
public final class Hkdf {

    public static final int HASH_LENGTH = 32;

    private Hkdf() {
    }

    public static byte[] hmacSha256(byte[] key, byte[]... parts) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            for (byte[] part : parts) {
                mac.update(part);
            }
            return mac.doFinal();
        } catch (GeneralSecurityException e) {
            throw new CryptoException("HMAC failure", e);
        }
    }

    /** Returns {output1, output2}, each 32 bytes. */
    public static byte[][] hkdf2(byte[] chainingKey, byte[] inputKeyMaterial) {
        byte[] tempKey = hmacSha256(chainingKey, inputKeyMaterial);
        byte[] output1 = hmacSha256(tempKey, new byte[] {0x01});
        byte[] output2 = hmacSha256(tempKey, output1, new byte[] {0x02});
        return new byte[][] {output1, output2};
    }
}
