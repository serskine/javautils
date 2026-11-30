package javautils.protocol;

import javautils.parser.Parser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.UncheckedIOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketAddress;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

import static javautils.protocol.PacketParserTest.*;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(10)
class PacketProtocolTest {
    private static class ReceivingProtocol extends PacketProtocol<String> {
        ReceivingProtocol(Parser<String> parser, DatagramSocket socket) {
            super(parser, socket);
        }

        ReceivingProtocol(Config<String> config) throws SocketException {
            super(config);
        }

        Optional<Packet<String>> receive() {
            return poll();
        }

        void transmit(Packet<String> packet) {
            send(packet);
        }
    }

    @Test
    void receivesOneCompletePacketPerPollWithoutStaleBytes() throws Exception {
        try (DatagramSocket receiver = loopbackSocket(); DatagramSocket sender = loopbackSocket()) {
            ReceivingProtocol protocol = new ReceivingProtocol(TEXT, receiver);
            PacketParser<String> parser = new PacketParser<>(TEXT);
            Packet<String> first = new Packet<>(packet("").messageId(), DESTINATION,
                new Address("127.0.0.1", 3456), new MessageId(new Address("::1", 2345), 99, 1),
                "long|\n\u00e9\uD83D\uDE00".repeat(100));
            send(sender, receiver, parser.describe(first).getBytes(StandardCharsets.UTF_8));
            Packet<String> actual = protocol.receive().orElseThrow();
            assertMessage(first.messageId(), actual.messageId());
            assertMessage(first.responseId().orElseThrow(), actual.responseId().orElseThrow());
            assertAddress(first.responseFrom().orElseThrow(), actual.responseFrom().orElseThrow());
            assertEquals(first.getPayload(), actual.getPayload());

            send(sender, receiver, parser.describe(packet("short")).getBytes(StandardCharsets.UTF_8));
            send(sender, receiver, parser.describe(packet("")).getBytes(StandardCharsets.UTF_8));
            assertEquals("short", protocol.receive().orElseThrow().getPayload().orElseThrow());
            assertEquals("", protocol.receive().orElseThrow().getPayload().orElseThrow());
            assertTrue(protocol.receive().isEmpty());
            assertFalse(receiver.isClosed());
        }
    }

    @Test
    void returnsEmptyOnlyWhenReceiveTimesOut() throws Exception {
        try (DatagramSocket receiver = loopbackSocket()) {
            receiver.setSoTimeout(5000);
            ReceivingProtocol protocol = new ReceivingProtocol(TEXT, receiver);
            assertEquals(100, receiver.getSoTimeout());
            assertTrue(protocol.receive().isEmpty());
        }
    }

    @Test
    void rejectsMalformedDatagramsAndCanReceiveTheNextPacket() throws Exception {
        try (DatagramSocket receiver = loopbackSocket(); DatagramSocket sender = loopbackSocket()) {
            ReceivingProtocol protocol = new ReceivingProtocol(TEXT, receiver);
            for (byte[] malformed : new byte[][] {
                new byte[0], "not a packet".getBytes(StandardCharsets.UTF_8),
                new byte[] {(byte) 0xc3, (byte) 0x28}
            }) {
                send(sender, receiver, malformed);
                assertThrows(IllegalArgumentException.class, protocol::receive);
            }
            send(sender, receiver, new PacketParser<>(TEXT).describe(packet("ok"))
                .getBytes(StandardCharsets.UTF_8));
            assertEquals("ok", protocol.receive().orElseThrow().getPayload().orElseThrow());
        }
    }

    @Test
    void propagatesPayloadParserFailure() throws Exception {
        IllegalStateException failure = new IllegalStateException("invalid payload");
        Parser<String> failingParser = new Parser<>() {
            @Override
            public String parse(String input) {
                throw failure;
            }

            @Override
            public String describe(String element) {
                return element;
            }
        };
        try (DatagramSocket receiver = loopbackSocket(); DatagramSocket sender = loopbackSocket()) {
            ReceivingProtocol protocol = new ReceivingProtocol(failingParser, receiver);
            send(sender, receiver, new PacketParser<>(TEXT).describe(packet("text"))
                .getBytes(StandardCharsets.UTF_8));
            assertSame(failure, assertThrows(IllegalStateException.class, protocol::receive));
        }
    }

    @Test
    void sendsAndReceivesAbsentPayloadWithoutInvokingParser() throws Exception {
        Parser<String> noPayloadParser = new Parser<>() {
            public String parse(String input) { throw new AssertionError("parse must not be called"); }
            public String describe(String element) { throw new AssertionError("describe must not be called"); }
        };
        try (DatagramSocket receiver = loopbackSocket(); DatagramSocket sender = loopbackSocket()) {
            ReceivingProtocol receiving = new ReceivingProtocol(noPayloadParser, receiver);
            ReceivingProtocol sending = new ReceivingProtocol(noPayloadParser, sender);
            Address destination = new Address(receiver.getLocalAddress().getHostAddress(),
                receiver.getLocalPort());
            sending.transmit(new Packet<>(packet("").messageId(), destination, null));
            Packet<String> actual = receiving.receive().orElseThrow();
            assertTrue(actual.getPayload().isEmpty());
            assertAddress(destination, actual.destination());
        }
    }

    @Test
    void surfacesSocketFailuresAndRejectsMissingDependencies() throws Exception {
        try (DatagramSocket receiver = loopbackSocket()) {
            assertThrows(NullPointerException.class, () -> new ReceivingProtocol(null, receiver));
            assertThrows(NullPointerException.class, () -> new ReceivingProtocol(TEXT, null));
            ReceivingProtocol protocol = new ReceivingProtocol(TEXT, receiver);
            receiver.close();
            assertThrows(UncheckedIOException.class, protocol::receive);
            assertThrows(UncheckedIOException.class, () -> new ReceivingProtocol(TEXT, receiver));
        }
    }

    @Test
    void supportsConfigConstructionAndExplicitClosure() throws Exception {
        PacketProtocol.Config<String> config = new PacketProtocol.Config<>();
        config.setPayloadParser(TEXT);
        config.setListenPort(0);
        config.setSocketTimeout(20);
        try (ReceivingProtocol protocol = new ReceivingProtocol(config)) {
            assertTrue(protocol.receive().isEmpty());
            protocol.close();
            assertThrows(UncheckedIOException.class, protocol::receive);
        }
        config.setSocketTimeout(-1);
        assertThrows(IllegalArgumentException.class, () -> new ReceivingProtocol(config));
        config.setSocketTimeout(100);
        config.setPayloadParser(null);
        assertThrows(NullPointerException.class, () -> new ReceivingProtocol(config));
    }

    @Test
    void explicitClosureAlsoClosesCallerSuppliedSocket() throws Exception {
        try (DatagramSocket socket = loopbackSocket()) {
            ReceivingProtocol protocol = new ReceivingProtocol(TEXT, socket);
            protocol.close();
            assertTrue(socket.isClosed());
        }
    }

    @Test
    void receivesMaximumSizedEnvelopeOverUdp() throws Exception {
        try (DatagramSocket receiver = loopbackSocket(); DatagramSocket sender = loopbackSocket()) {
            ReceivingProtocol protocol = new ReceivingProtocol(TEXT, receiver);
            String envelope = envelopeOfSize(PacketParser.MAX_DATAGRAM_BYTES);
            send(sender, receiver, envelope.getBytes(StandardCharsets.UTF_8));
            Packet<String> actual = protocol.receive().orElseThrow();
            assertEquals(envelope, new PacketParser<>(TEXT).describe(actual));
        }
    }

    @Test
    void respectsDatagramOffsetAndLengthAndRejectsOversizedDatagrams() throws Exception {
        byte[] envelope = new PacketParser<>(TEXT).describe(packet("offset"))
            .getBytes(StandardCharsets.UTF_8);
        try (DatagramSocket socket = new DatagramSocket((SocketAddress) null) {
            @Override
            public void receive(DatagramPacket datagram) {
                byte[] padded = new byte[envelope.length + 10];
                System.arraycopy(envelope, 0, padded, 3, envelope.length);
                datagram.setData(padded, 3, envelope.length);
            }
        }) {
            assertEquals("offset", new ReceivingProtocol(TEXT, socket).receive()
                .orElseThrow().getPayload().orElseThrow());
        }
        // IPv4 cannot send an oversized datagram; simulate the receive sentinel.
        try (DatagramSocket socket = new DatagramSocket((SocketAddress) null) {
            @Override
            public void receive(DatagramPacket datagram) {
                assertEquals(PacketParser.MAX_DATAGRAM_BYTES + 1, datagram.getLength());
                datagram.setLength(PacketParser.MAX_DATAGRAM_BYTES + 1);
            }
        }) {
            ReceivingProtocol protocol = new ReceivingProtocol(TEXT, socket);
            assertThrows(IllegalArgumentException.class, protocol::receive);
        }
    }

    private static DatagramSocket loopbackSocket() throws SocketException {
        return new DatagramSocket(0, InetAddress.getLoopbackAddress());
    }

    @Test
    void sendsCompletePacketsToDestinationRatherThanSourceOrReplyAddress() throws Exception {
        try (DatagramSocket receiver = loopbackSocket(); DatagramSocket sender = loopbackSocket()) {
            ReceivingProtocol receiving = new ReceivingProtocol(TEXT, receiver);
            ReceivingProtocol sending = new ReceivingProtocol(TEXT, sender);
            Address destination = new Address(receiver.getLocalAddress().getHostAddress(),
                receiver.getLocalPort());
            Packet<String> expected = new Packet<>(packet("").messageId(), destination,
                new Address("198.51.100.1", 8888),
                new MessageId(new Address("192.0.2.1", 9999), 15, 3), "hello|\n\u00e9\uD83D\uDE00");
            sending.transmit(expected);
            Packet<String> actual = receiving.receive().orElseThrow();
            assertMessage(expected.messageId(), actual.messageId());
            assertMessage(expected.responseId().orElseThrow(), actual.responseId().orElseThrow());
            assertAddress(expected.responseFrom().orElseThrow(), actual.responseFrom().orElseThrow());
            assertAddress(destination, actual.destination());
            assertEquals(expected.getPayload(), actual.getPayload());
            sending.transmit(new Packet<>(packet("").messageId(), destination, ""));
            assertEquals("", receiving.receive().orElseThrow().getPayload().orElseThrow());
            sending.transmit(new Packet<>(packet("").messageId(), destination, null));
            Packet<String> noPayload = receiving.receive().orElseThrow();
            assertTrue(noPayload.getPayload().isEmpty());
            assertTrue(noPayload.responseFrom().isEmpty());
            assertTrue(noPayload.responseId().isEmpty());
            assertTrue(receiving.receive().isEmpty());
        }
    }

    @Test
    void rejectsMissingOrInvalidDestinationsAndOversizedPacketsBeforeSending() throws Exception {
        try (DatagramSocket sender = loopbackSocket()) {
            ReceivingProtocol protocol = new ReceivingProtocol(TEXT, sender);
            assertThrows(NullPointerException.class, () -> protocol.transmit(null));
            assertThrows(NullPointerException.class, () -> new Packet<>(packet("").messageId(), null, "text"));
            for (Address destination : new Address[] {
                new Address(null, 1234), new Address("", 1234),
                new Address("127.0.0.1", 0), new Address("127.0.0.1", -1),
                new Address("127.0.0.1", 65536)
            }) {
                assertThrows(IllegalArgumentException.class, () -> protocol.transmit(
                    new Packet<>(packet("").messageId(), destination, "text")));
            }
            assertThrows(IllegalArgumentException.class, () -> protocol.transmit(
                new Packet<>(packet("").messageId(), new Address("127.0.0.1", 1234),
                    "x".repeat(PacketAssembler.MAX_BYTES + 1))));
        }
    }

    @Test
    void propagatesSendAndPayloadEncodingFailures() throws Exception {
        try (DatagramSocket sender = loopbackSocket()) {
            ReceivingProtocol protocol = new ReceivingProtocol(TEXT, sender);
            Packet<String> packet = new Packet<>(packet("").messageId(),
                new Address("127.0.0.1", 1234), "text");
            sender.close();
            assertThrows(UncheckedIOException.class, () -> protocol.transmit(packet));
        }
        IllegalStateException failure = new IllegalStateException("Cannot encode payload");
        Parser<String> failing = new Parser<>() {
            public String parse(String input) { return input; }
            public String describe(String element) { throw failure; }
        };
        try (DatagramSocket sender = loopbackSocket()) {
            ReceivingProtocol protocol = new ReceivingProtocol(failing, sender);
            assertSame(failure, assertThrows(IllegalStateException.class, () -> protocol.transmit(
                new Packet<>(packet("").messageId(), new Address("127.0.0.1", 1234), "text"))));
        }
    }

    @Test
    void sendsMaximumSizedDestinationEnvelope() throws Exception {
        try (DatagramSocket receiver = loopbackSocket(); DatagramSocket sender = loopbackSocket()) {
            receiver.setReceiveBufferSize(1024 * 1024);
            ReceivingProtocol receiving = new ReceivingProtocol(TEXT, receiver);
            ReceivingProtocol sending = new ReceivingProtocol(TEXT, sender);
            Address destination = new Address(receiver.getLocalAddress().getHostAddress(),
                receiver.getLocalPort());
            PacketParser<String> codec = new PacketParser<>(TEXT);
            int overhead = codec.describe(new Packet<>(packet("").messageId(), destination, ""))
                .length() - codec.describe(packet("")).length();
            Packet<String> base = codec.parse(envelopeOfSize(PacketParser.MAX_DATAGRAM_BYTES - overhead));
            Packet<String> expected = new Packet<>(base.messageId(), destination,
                base.getPayload().orElseThrow());
            assertEquals(PacketParser.MAX_DATAGRAM_BYTES, codec.describe(expected).length());
            sending.transmit(expected);
            Optional<Packet<String>> result = Optional.empty();
            for (int i = 0; i < 100 && result.isEmpty(); i++) {
                result = receiving.receive();
            }
            Packet<String> actual = result.orElseThrow();
            assertEquals(expected.getPayload(), actual.getPayload());
            assertEquals(0, actual.messageId().part());
            assertTrue(actual.messageId().numParts() > 1);
            assertEquals(expected.messageId().id(), actual.messageId().id());
        }
    }

    private static void send(DatagramSocket sender, DatagramSocket receiver, byte[] bytes)
        throws Exception {
        sender.send(new DatagramPacket(bytes, bytes.length,
            receiver.getLocalAddress(), receiver.getLocalPort()));
    }

    @Test
    void splitsOnceAndParsesOnlyAfterReorderedUtf8PartsComplete() throws Exception {
        java.util.concurrent.atomic.AtomicInteger descriptions = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger parses = new java.util.concurrent.atomic.AtomicInteger();
        Parser<String> framed = new Parser<>() {
            public String describe(String element) {
                descriptions.incrementAndGet();
                return "[" + element + "]";
            }
            public String parse(String input) {
                parses.incrementAndGet();
                if (!input.startsWith("[") || !input.endsWith("]")) {
                    throw new IllegalArgumentException("Not a complete framed payload");
                }
                return input.substring(1, input.length() - 1);
            }
        };
        java.util.List<byte[]> sent = new java.util.ArrayList<>();
        try (DatagramSocket socket = new DatagramSocket((SocketAddress) null) {
            @Override
            public void send(DatagramPacket packet) {
                assertTrue(packet.getLength() <= PacketProtocol.SEND_DATAGRAM_BYTES);
                sent.add(java.util.Arrays.copyOfRange(packet.getData(),
                    packet.getOffset(), packet.getOffset() + packet.getLength()));
            }
        }) {
            ReceivingProtocol sending = new ReceivingProtocol(framed, socket);
            sending.transmit(packet("\u00e9\uD83D\uDE00|".repeat(2000)));
        }
        assertEquals(1, descriptions.get());
        assertTrue(sent.size() > 1);
        PacketParser<String> codec = new PacketParser<>(TEXT);
        for (int i = 0; i < sent.size(); i++) {
            PacketParser.Fragment<String> part = codec.parseFragment(
                new String(sent.get(i), StandardCharsets.UTF_8));
            assertEquals(i, part.packet().messageId().part());
            assertEquals(sent.size(), part.packet().messageId().numParts());
        }
        java.util.Collections.reverse(sent);
        sent.add(1, sent.get(0));
        java.util.ArrayDeque<byte[]> received = new java.util.ArrayDeque<>(sent);
        try (DatagramSocket socket = new DatagramSocket((SocketAddress) null) {
            @Override
            public void receive(DatagramPacket packet) {
                packet.setData(received.removeFirst());
                packet.setAddress(InetAddress.getLoopbackAddress());
                packet.setPort(1234);
            }
        }) {
            ReceivingProtocol receiving = new ReceivingProtocol(framed, socket);
            for (int i = 0; i < sent.size() - 1; i++) {
                assertTrue(receiving.receive().isEmpty());
                assertEquals(0, parses.get());
            }
            Packet<String> result = receiving.receive().orElseThrow();
            assertEquals("\u00e9\uD83D\uDE00|".repeat(2000), result.getPayload().orElseThrow());
            assertEquals(0, result.messageId().part());
            assertEquals(sent.size() - 1, result.messageId().numParts());
            assertEquals(1, parses.get());
        }
    }

    @Test
    void rejectsPartialSendInputAndMetadataThatCannotFitBeforeSending() throws Exception {
        try (DatagramSocket socket = new DatagramSocket((SocketAddress) null) {
            @Override
            public void send(DatagramPacket packet) {
                fail("No datagram should have been sent");
            }
        }) {
            ReceivingProtocol sending = new ReceivingProtocol(TEXT, socket);
            assertThrows(IllegalArgumentException.class, () -> sending.transmit(
                new Packet<>(new MessageId(DESTINATION, 1, 0, 0, 2), DESTINATION, "x")));
            assertThrows(IllegalArgumentException.class, () -> sending.transmit(
                new Packet<>(new MessageId(new Address("x".repeat(2000), 1), 1, 0),
                    DESTINATION, "x")));
        }
    }

    @Test
    void sendsExactMessageByteLimitUsingBoundedConsecutiveParts() throws Exception {
        java.util.concurrent.atomic.AtomicInteger totalBytes = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger parts = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger expectedParts = new java.util.concurrent.atomic.AtomicInteger();
        PacketParser<String> codec = new PacketParser<>(TEXT);
        try (DatagramSocket socket = new DatagramSocket((SocketAddress) null) {
            @Override
            public void send(DatagramPacket datagram) {
                assertTrue(datagram.getLength() <= PacketProtocol.SEND_DATAGRAM_BYTES);
                PacketParser.Fragment<String> fragment = codec.parseFragment(
                    new String(datagram.getData(), datagram.getOffset(), datagram.getLength(),
                        StandardCharsets.UTF_8));
                assertEquals(parts.getAndIncrement(), fragment.packet().messageId().part());
                totalBytes.addAndGet(fragment.bytes().length);
                if (expectedParts.get() == 0) {
                    expectedParts.set(fragment.packet().messageId().numParts());
                }
                assertEquals(expectedParts.get(), fragment.packet().messageId().numParts());
            }
        }) {
            new ReceivingProtocol(TEXT, socket).transmit(packet("x".repeat(PacketAssembler.MAX_BYTES)));
        }
        assertEquals(PacketAssembler.MAX_BYTES, totalBytes.get());
        assertEquals(expectedParts.get(), parts.get());
        assertTrue(parts.get() > 1);
    }
}
