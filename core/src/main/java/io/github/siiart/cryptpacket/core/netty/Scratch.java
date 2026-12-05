package io.github.siiart.cryptpacket.core.netty;

import io.netty.util.concurrent.FastThreadLocal;

/**
 * Work arrays for one record, shared by the encoders and decoders of a thread so that a record costs no array of its
 * own size. A record is sealed or opened without calling out to other handlers, and only its own bytes are copied
 * out, so nothing of one record or connection reaches another.
 */
final class Scratch {

    /** The longest sealed record; a record's length is a u16. */
    static final int SIZE = 0xffff;

    private static final FastThreadLocal<Scratch> CURRENT = new FastThreadLocal<>() {
        @Override
        protected Scratch initialValue() {
            return new Scratch();
        }
    };

    final byte[] plaintext = new byte[SIZE];
    final byte[] record = new byte[SIZE];

    private Scratch() {
    }

    static Scratch current() {
        return CURRENT.get();
    }
}
