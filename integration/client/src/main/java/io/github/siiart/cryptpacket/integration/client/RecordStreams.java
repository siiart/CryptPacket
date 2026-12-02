package io.github.siiart.cryptpacket.integration.client;

import io.github.siiart.cryptpacket.core.record.RecordCipher;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;

/** Blocking stream wrappers for the u16-length record framing used by the core record layer. */
final class RecordStreams {

    private static final int MAX_FRAME = 0xffff;

    private RecordStreams() {
    }

    static final class In extends InputStream {

        private final DataInputStream raw;
        private final RecordCipher cipher;
        private byte[] buffer = new byte[0];
        private int position;

        In(InputStream raw, RecordCipher cipher) {
            this.raw = new DataInputStream(raw);
            this.cipher = cipher;
        }

        @Override
        public int read() throws IOException {
            if (!fill()) {
                return -1;
            }
            return buffer[position++] & 0xff;
        }

        @Override
        public int read(byte[] target, int offset, int length) throws IOException {
            if (!fill()) {
                return -1;
            }
            int count = Math.min(length, buffer.length - position);
            System.arraycopy(buffer, position, target, offset, count);
            position += count;
            return count;
        }

        private boolean fill() throws IOException {
            while (position >= buffer.length) {
                int high = raw.read();
                if (high < 0) {
                    return false;
                }
                int length = (high << 8) | raw.readUnsignedByte();
                byte[] record = new byte[length];
                raw.readFully(record);
                buffer = cipher.open(record);
                position = 0;
            }
            return true;
        }
    }

    static final class Out extends OutputStream {

        private final OutputStream raw;
        private final RecordCipher cipher;

        Out(OutputStream raw, RecordCipher cipher) {
            this.raw = raw;
            this.cipher = cipher;
        }

        @Override
        public void write(int value) throws IOException {
            write(new byte[] {(byte) value}, 0, 1);
        }

        @Override
        public void write(byte[] source, int offset, int length) throws IOException {
            int max = MAX_FRAME - cipher.overhead();
            int end = offset + length;
            for (int start = offset; start < end; start += max) {
                byte[] record = cipher.seal(Arrays.copyOfRange(source, start, Math.min(end, start + max)));
                raw.write(record.length >>> 8);
                raw.write(record.length);
                raw.write(record);
            }
        }

        @Override
        public void flush() throws IOException {
            raw.flush();
        }
    }
}
