package io.github.siiart.cryptpacket.core.negotiation;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.siiart.cryptpacket.core.HandshakeException;
import io.github.siiart.cryptpacket.core.HandshakeException.Reason;
import io.github.siiart.cryptpacket.core.suite.SuiteRegistry;
import io.github.siiart.cryptpacket.core.trust.InMemoryTrustStore;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class MessagesTest {

    @Test
    void helloRoundTrips() throws HandshakeException {
        byte[] encoded = Messages.encodeHello(List.of("suite-a", "suite-b"));
        Messages.Hello hello = Messages.decodeHello(encoded);
        assertEquals(Messages.PROTOCOL_VERSION, hello.version());
        assertEquals(List.of("suite-a", "suite-b"), hello.suites());
    }

    @Test
    void selectionRoundTrips() throws HandshakeException {
        byte[] handshake = {1, 2, 3, 4};
        Messages.Selection selection = Messages.decodeSelection(Messages.encodeSelection("suite-a", handshake));
        assertEquals("suite-a", selection.suite());
        assertArrayEquals(handshake, selection.handshake());
    }

    @Test
    void rejectsTruncatedHello() {
        byte[] encoded = Messages.encodeHello(List.of("suite-a"));
        byte[] truncated = Arrays.copyOf(encoded, encoded.length - 1);
        assertBad(() -> Messages.decodeHello(truncated));
    }

    @Test
    void rejectsTrailingBytesInHello() {
        byte[] encoded = Arrays.copyOf(Messages.encodeHello(List.of("suite-a")), 12);
        assertBad(() -> Messages.decodeHello(encoded));
    }

    @Test
    void rejectsZeroSuiteCount() {
        assertBad(() -> Messages.decodeHello(new byte[] {Messages.PROTOCOL_VERSION, 0}));
    }

    @Test
    void rejectsInvalidSuiteIdOnTheWire() {
        byte[] encoded = Messages.encodeHello(List.of("suite-a"));
        encoded[2 + 1] = 'S';
        assertBad(() -> Messages.decodeHello(encoded));
    }

    @Test
    void rejectsInvalidSuiteIdWhenEncoding() {
        assertThrows(IllegalArgumentException.class, () -> Messages.encodeHello(List.of("Bad Id")));
        assertThrows(IllegalArgumentException.class, () -> Messages.encodeHello(List.of()));
    }

    @Test
    void prologueDependsOnHelloAndSuite() {
        byte[] helloA = Messages.encodeHello(List.of("suite-a", "suite-b"));
        byte[] helloB = Messages.encodeHello(List.of("suite-b"));
        assertFalse(Arrays.equals(Messages.prologue(helloA, "suite-b"), Messages.prologue(helloB, "suite-b")));
        assertFalse(Arrays.equals(Messages.prologue(helloA, "suite-a"), Messages.prologue(helloA, "suite-b")));
    }

    @Test
    void futureVersionHelloIsNotParsed() throws HandshakeException {
        byte[] future = {Messages.PROTOCOL_VERSION + 1, (byte) 0xff, (byte) 0xff};
        Messages.Hello hello = Messages.decodeHello(future);
        assertEquals(Messages.PROTOCOL_VERSION + 1, hello.version());
        assertEquals(List.of(), hello.suites());

        ClientNegotiator client = new ClientNegotiator(SuiteRegistry.defaults(), ClientPolicy.defaults(),
                new InMemoryTrustStore(), "server");
        HandshakeException e = assertThrows(HandshakeException.class, () -> client.onHello(future));
        assertEquals(Reason.UNSUPPORTED_VERSION, e.reason());
    }

    @Test
    void rejectsEmptyHello() {
        assertBad(() -> Messages.decodeHello(new byte[0]));
        assertBad(() -> Messages.decodeHello(new byte[] {Messages.PROTOCOL_VERSION}));
    }
    private static void assertBad(org.junit.jupiter.api.function.Executable executable) {
        HandshakeException e = assertThrows(HandshakeException.class, executable);
        assertEquals(Reason.BAD_MESSAGE, e.reason());
    }
}
