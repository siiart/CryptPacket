package io.github.siiart.cryptpacket.core.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.HexFormat;
import org.junit.jupiter.api.Test;

class X25519Test {

    private static final HexFormat HEX = HexFormat.of();

    private static final String ALICE_PRIVATE = "77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a";
    private static final String ALICE_PUBLIC = "8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a";
    private static final String BOB_PRIVATE = "5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb";
    private static final String BOB_PUBLIC = "de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f";
    private static final String SHARED = "4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742";

    @Test
    void derivesPublicKeysFromRfc7748Vectors() {
        assertArrayEquals(HEX.parseHex(ALICE_PUBLIC), X25519.fromPrivate(HEX.parseHex(ALICE_PRIVATE)).publicKey());
        assertArrayEquals(HEX.parseHex(BOB_PUBLIC), X25519.fromPrivate(HEX.parseHex(BOB_PRIVATE)).publicKey());
    }

    @Test
    void agreesOnRfc7748SharedSecret() {
        byte[] expected = HEX.parseHex(SHARED);
        assertArrayEquals(expected, X25519.agree(HEX.parseHex(ALICE_PRIVATE), HEX.parseHex(BOB_PUBLIC)));
        assertArrayEquals(expected, X25519.agree(HEX.parseHex(BOB_PRIVATE), HEX.parseHex(ALICE_PUBLIC)));
    }

    @Test
    void rejectsLowOrderPeerKey() {
        assertThrows(CryptoException.class,
                () -> X25519.agree(HEX.parseHex(ALICE_PRIVATE), new byte[X25519.KEY_LENGTH]));
    }

    @Test
    void rejectsWrongKeyLength() {
        assertThrows(CryptoException.class, () -> X25519.fromPrivate(new byte[31]));
    }
}
