package io.github.siiart.cryptpacket.core.noise;

import io.github.siiart.cryptpacket.core.record.RecordCipher;

/** Post-handshake transport: one CipherState per direction, empty associated data. */
public final class NoiseTransport implements RecordCipher {

    private static final byte[] NO_AD = new byte[0];

    private final CipherState send;
    private final CipherState receive;

    NoiseTransport(CipherState send, CipherState receive) {
        this.send = send;
        this.receive = receive;
    }

    @Override
    public int overhead() {
        return CipherState.TAG_LENGTH;
    }

    @Override
    public byte[] seal(byte[] plaintext) {
        return send.encryptWithAd(NO_AD, plaintext);
    }

    @Override
    public byte[] open(byte[] record) {
        return receive.decryptWithAd(NO_AD, record);
    }

    @Override
    public int seal(byte[] plaintext, int length, byte[] record) {
        return send.encryptWithAd(NO_AD, plaintext, length, record);
    }

    @Override
    public int open(byte[] record, int length, byte[] plaintext) {
        return receive.decryptWithAd(NO_AD, record, length, plaintext);
    }
}
