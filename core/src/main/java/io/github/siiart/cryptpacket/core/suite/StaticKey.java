package io.github.siiart.cryptpacket.core.suite;

/** A server's long-term identity key pair, in the raw encoding of its suite. */
public record StaticKey(byte[] privateKey, byte[] publicKey) {
}
