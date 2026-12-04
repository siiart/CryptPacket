package io.github.siiart.cryptpacket.core.suite;

import io.github.siiart.cryptpacket.core.HandshakeException;
import io.github.siiart.cryptpacket.core.record.RecordCipher;

/**
 * A key-exchange and record-protection scheme that can be negotiated by id.
 * New schemes are added by implementing this interface and registering it in
 * a {@link SuiteRegistry}.
 */
public interface HandshakeSuite {

    /**
     * Wire id: lowercase letters, digits, and {@code . _ + -}, at most 64 characters,
     * starting with a letter or digit. See {@link SuiteIds}.
     */
    String id();

    /**
     * The kind of identity key the suite uses (lowercase letters and digits). Suites of the same type share one
     * server identity, so a client that trusts the key under one of them can accept it under another.
     */
    String identityType();

    StaticKey generateIdentity();

    /** Rebuilds an identity from its private key; throws {@link IllegalArgumentException} if it is invalid. */
    StaticKey identityFromPrivate(byte[] privateKey);

    ClientSession newClient(byte[] prologue);

    ServerSession newServer(byte[] prologue, StaticKey identity);

    interface ClientSession {

        byte[] firstMessage() throws HandshakeException;

        /** Consumes the server's message; afterwards the keys below are available. */
        void receive(byte[] message) throws HandshakeException;

        byte[] serverPublicKey();

        RecordCipher transport();
    }

    interface ServerSession {

        /** Consumes the client's first message and returns the reply. */
        byte[] respond(byte[] firstMessage) throws HandshakeException;

        RecordCipher transport();
    }
}
