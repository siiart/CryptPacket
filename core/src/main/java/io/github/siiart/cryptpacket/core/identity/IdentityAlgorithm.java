package io.github.siiart.cryptpacket.core.identity;

import io.github.siiart.cryptpacket.core.crypto.Ed25519;
import io.github.siiart.cryptpacket.core.crypto.MlDsa;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.UnaryOperator;

/** A signature algorithm a server identity can use. The ids are part of the wire format and never change. */
public enum IdentityAlgorithm {

    ML_DSA_65(1, "ml-dsa-65", MlDsa.PUBLIC_KEY_LENGTH, MlDsa.SIGNATURE_LENGTH),
    ED25519(2, "ed25519", Ed25519.PUBLIC_KEY_LENGTH, Ed25519.SIGNATURE_LENGTH);

    /** What a new identity uses unless the configuration says otherwise: secure against a quantum computer. */
    public static final List<IdentityAlgorithm> DEFAULT = List.of(ML_DSA_65);

    /** Both algorithms use a 32-byte seed as their private key. */
    public static final int SEED_LENGTH = 32;

    private final int id;
    private final String configName;
    private final int publicKeyLength;
    private final int signatureLength;

    IdentityAlgorithm(int id, String configName, int publicKeyLength, int signatureLength) {
        this.id = id;
        this.configName = configName;
        this.publicKeyLength = publicKeyLength;
        this.signatureLength = signatureLength;
    }

    public int id() {
        return id;
    }

    /** The name used in configuration files. */
    public String configName() {
        return configName;
    }

    public int publicKeyLength() {
        return publicKeyLength;
    }

    public int signatureLength() {
        return signatureLength;
    }

    // A switch with no default: a new algorithm does not compile until each of these handles it.
    byte[] publicKey(byte[] seed) {
        return switch (this) {
            case ML_DSA_65 -> MlDsa.publicKey(seed);
            case ED25519 -> Ed25519.publicKey(seed);
        };
    }

    UnaryOperator<byte[]> signer(byte[] seed) {
        return switch (this) {
            case ML_DSA_65 -> MlDsa.signer(seed);
            case ED25519 -> Ed25519.signer(seed);
        };
    }

    boolean verify(byte[] publicKey, byte[] message, byte[] signature) {
        return switch (this) {
            case ML_DSA_65 -> MlDsa.verify(publicKey, message, signature);
            case ED25519 -> Ed25519.verify(publicKey, message, signature);
        };
    }

    static IdentityAlgorithm fromId(int id) {
        for (IdentityAlgorithm algorithm : values()) {
            if (algorithm.id == id) {
                return algorithm;
            }
        }
        throw new IllegalArgumentException("unknown identity algorithm " + id);
    }

    /**
     * Reads {@code ml-dsa-65}, {@code ed25519} or {@code ml-dsa-65+ed25519}; the result is in wire order whatever
     * the order of the text. Throws {@link IllegalArgumentException} for anything else.
     */
    public static List<IdentityAlgorithm> parse(String text) {
        List<IdentityAlgorithm> found = new ArrayList<>();
        for (String part : text.trim().toLowerCase(Locale.ROOT).split("\\+", -1)) {
            IdentityAlgorithm match = null;
            for (IdentityAlgorithm algorithm : values()) {
                if (algorithm.configName.equals(part.trim())) {
                    match = algorithm;
                }
            }
            if (match == null) {
                throw new IllegalArgumentException("unknown identity algorithm: " + part.trim());
            }
            if (found.contains(match)) {
                throw new IllegalArgumentException("identity algorithm listed twice: " + part.trim());
            }
            found.add(match);
        }
        found.sort(Comparator.comparingInt(IdentityAlgorithm::id));
        return List.copyOf(found);
    }

    /** The configuration text of an algorithm list, e.g. {@code ml-dsa-65+ed25519}. */
    public static String describe(List<IdentityAlgorithm> algorithms) {
        return String.join("+", algorithms.stream().map(IdentityAlgorithm::configName).toList());
    }
}
