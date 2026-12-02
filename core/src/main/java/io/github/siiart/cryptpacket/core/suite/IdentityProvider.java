package io.github.siiart.cryptpacket.core.suite;

/** Supplies the server identity key for a suite. */
public interface IdentityProvider {

    StaticKey identityFor(HandshakeSuite suite);
}
