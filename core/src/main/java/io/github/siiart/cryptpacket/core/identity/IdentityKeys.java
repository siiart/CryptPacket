package io.github.siiart.cryptpacket.core.identity;

import io.github.siiart.cryptpacket.core.crypto.CryptoException;
import io.github.siiart.cryptpacket.core.suite.StaticKey;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * The server's long-term identity: one or two signature keys that sign each handshake. In a {@link StaticKey}
 * the private part is the seeds and the public part is the list of public keys; both are plain byte strings, so
 * the key store and the trust store need to know nothing about the algorithms.
 *
 * <pre>
 *   secret:     { algorithm id (1), seed (32) } per algorithm, in id order
 *   public:     count (1), then { algorithm id (1), length (2), public key } per algorithm, in id order
 *   signatures: { length (2), signature } per algorithm of the public part, in the same order
 * </pre>
 *
 * The fingerprint of the public part covers the set of algorithms, so a server cannot be moved from two
 * signatures to one without the pin changing.
 */
public final class IdentityKeys {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final byte[] CONTEXT = "CryptPacket identity v1\0".getBytes(StandardCharsets.US_ASCII);

    private IdentityKeys() {
    }

    /** A fresh identity; the algorithms are used in wire order whatever the order given. */
    public static StaticKey generate(List<IdentityAlgorithm> algorithms) {
        if (algorithms.isEmpty() || algorithms.size() != algorithms.stream().distinct().count()) {
            throw new IllegalArgumentException("an identity needs one or two different algorithms");
        }
        ByteArrayOutputStream secret = new ByteArrayOutputStream();
        for (IdentityAlgorithm algorithm : sorted(algorithms)) {
            byte[] seed = new byte[IdentityAlgorithm.SEED_LENGTH];
            RANDOM.nextBytes(seed);
            secret.write(algorithm.id());
            secret.writeBytes(seed);
        }
        return fromSecret(secret.toByteArray());
    }

    /** Rebuilds an identity from its private part; throws {@link IllegalArgumentException} if it is invalid. */
    public static StaticKey fromSecret(byte[] secret) {
        List<Entry> entries = parseSecret(secret);
        ByteArrayOutputStream publicPart = new ByteArrayOutputStream();
        publicPart.write(entries.size());
        for (Entry entry : entries) {
            byte[] key = entry.algorithm.publicKey(entry.seed);
            publicPart.write(entry.algorithm.id());
            publicPart.write(key.length >>> 8);
            publicPart.write(key.length);
            publicPart.writeBytes(key);
        }
        return new StaticKey(secret.clone(), publicPart.toByteArray());
    }

    /** The algorithms of an identity, from its private part. */
    public static List<IdentityAlgorithm> algorithms(byte[] secret) {
        return parseSecret(secret).stream().map(entry -> entry.algorithm).toList();
    }

    /** Signs what the handshake binds to this connection; every algorithm of the identity signs it. */
    public static byte[] sign(byte[] secret, byte[] binding) {
        byte[] message = message(binding);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (UnaryOperator<byte[]> signer : signersFor(secret)) {
            byte[] signature = signer.apply(message);
            out.write(signature.length >>> 8);
            out.write(signature.length);
            out.writeBytes(signature);
        }
        return out.toByteArray();
    }

    // The keys are expanded from their seeds once and kept: a server signs for every login with the same few
    // identities. Measured, the expansion is about 50 of the 330 microseconds an ML-DSA-65 signature took.
    private static final int CACHED_IDENTITIES = 4;
    private static final Map<ByteBuffer, List<UnaryOperator<byte[]>>> SIGNERS =
            new LinkedHashMap<>(8, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<ByteBuffer, List<UnaryOperator<byte[]>>> eldest) {
                    return size() > CACHED_IDENTITIES;
                }
            };

    private static List<UnaryOperator<byte[]>> signersFor(byte[] secret) {
        ByteBuffer key = ByteBuffer.wrap(secret.clone());
        synchronized (SIGNERS) {
            List<UnaryOperator<byte[]>> cached = SIGNERS.get(key);
            if (cached != null) {
                return cached;
            }
        }
        List<UnaryOperator<byte[]>> signers = parseSecret(secret).stream()
                .map(entry -> entry.algorithm.signer(entry.seed)).toList();
        synchronized (SIGNERS) {
            SIGNERS.put(key, signers);
        }
        return signers;
    }

    /**
     * Checks that every algorithm of {@code publicPart} signed {@code binding}; throws {@link CryptoException}
     * for a malformed key list, a malformed signature list or a signature that does not verify.
     */
    public static void verify(byte[] publicPart, byte[] signatures, byte[] binding) {
        byte[] message = message(binding);
        int keyAt = 0;
        int signatureAt = 0;
        int count = at(publicPart, keyAt++);
        if (count < 1 || count > IdentityAlgorithm.values().length) {
            throw new CryptoException("bad identity: " + count + " keys");
        }
        int previousId = 0;
        for (int i = 0; i < count; i++) {
            int id = at(publicPart, keyAt++);
            IdentityAlgorithm algorithm = lookup(id);
            if (id <= previousId) {
                throw new CryptoException("bad identity: algorithms out of order");
            }
            previousId = id;
            int keyLength = (at(publicPart, keyAt++) << 8) | at(publicPart, keyAt++);
            if (keyLength != algorithm.publicKeyLength() || keyAt + keyLength > publicPart.length) {
                throw new CryptoException("bad identity: wrong key length for " + algorithm.configName());
            }
            byte[] key = java.util.Arrays.copyOfRange(publicPart, keyAt, keyAt + keyLength);
            keyAt += keyLength;

            int signatureLength = (at(signatures, signatureAt++) << 8) | at(signatures, signatureAt++);
            if (signatureLength != algorithm.signatureLength() || signatureAt + signatureLength > signatures.length) {
                throw new CryptoException("bad identity signature length for " + algorithm.configName());
            }
            byte[] signature = java.util.Arrays.copyOfRange(signatures, signatureAt, signatureAt + signatureLength);
            signatureAt += signatureLength;
            if (!algorithm.verify(key, message, signature)) {
                throw new CryptoException("the " + algorithm.configName() + " signature of the server is not valid");
            }
        }
        if (keyAt != publicPart.length || signatureAt != signatures.length) {
            throw new CryptoException("bad identity: unexpected trailing bytes");
        }
    }

    private static byte[] message(byte[] binding) {
        byte[] message = new byte[CONTEXT.length + binding.length];
        System.arraycopy(CONTEXT, 0, message, 0, CONTEXT.length);
        System.arraycopy(binding, 0, message, CONTEXT.length, binding.length);
        return message;
    }

    private static int at(byte[] bytes, int index) {
        if (index >= bytes.length) {
            throw new CryptoException("identity data too short");
        }
        return bytes[index] & 0xFF;
    }

    private static IdentityAlgorithm lookup(int id) {
        try {
            return IdentityAlgorithm.fromId(id);
        } catch (IllegalArgumentException e) {
            throw new CryptoException("the server uses an unknown identity algorithm (" + id + ")", e);
        }
    }

    private static List<IdentityAlgorithm> sorted(List<IdentityAlgorithm> algorithms) {
        return algorithms.stream().sorted(java.util.Comparator.comparingInt(IdentityAlgorithm::id)).toList();
    }

    private record Entry(IdentityAlgorithm algorithm, byte[] seed) {
    }

    private static List<Entry> parseSecret(byte[] secret) {
        int entryLength = 1 + IdentityAlgorithm.SEED_LENGTH;
        if (secret.length == 0 || secret.length % entryLength != 0
                || secret.length / entryLength > IdentityAlgorithm.values().length) {
            throw new IllegalArgumentException("malformed identity key");
        }
        List<Entry> entries = new ArrayList<>();
        int previousId = 0;
        for (int offset = 0; offset < secret.length; offset += entryLength) {
            int id = secret[offset] & 0xFF;
            if (id <= previousId) {
                throw new IllegalArgumentException("malformed identity key: algorithms out of order");
            }
            previousId = id;
            entries.add(new Entry(IdentityAlgorithm.fromId(id),
                    java.util.Arrays.copyOfRange(secret, offset + 1, offset + entryLength)));
        }
        return entries;
    }
}
