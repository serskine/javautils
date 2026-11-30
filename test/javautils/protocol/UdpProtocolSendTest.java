package javautils.protocol;

import javautils.protocol.udp.UdpPacket;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.UncheckedIOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(10)
class UdpProtocolSendTest {
    private static UdpPacket packet(Address destination, byte[] payload) {
        UdpPacket packet = new UdpPacket();
        packet.setDestination(destination);
        packet.setPayload(payload);
        return packet;
    }

    @Test
    void sendsAllHeadersAndBinaryEmptyAndAbsentPayloads() throws Exception {
        try (DatagramSocket receiver = new DatagramSocket(0, InetAddress.getLoopbackAddress())) {
            receiver.setSoTimeout(2000);
            Address destination = new Address(receiver.getLocalAddress().getHostAddress(),
                receiver.getLocalPort());
            int replyPort;
            try (DatagramSocket replySocket = new DatagramSocket(0)) {
                replyPort = replySocket.getLocalPort();
            }
            for (byte[] payload : new byte[][] {{0, (byte) 0xff, '|', (byte) 0xc3}, {}, null}) {
                UdpPacket packet = packet(destination, payload);
                packet.setSource(new Address("192.0.2.1", 1234));
                packet.setRespondTo(new Address("::1", replyPort));
                packet.setMessageId(new MessageId(new Address("198.51.100.1", 5678), 42, 3, 2, 4));
                packet.setResponseFrom(new MessageId(new Address("203.0.113.1", 6789), 24, 2, 1, 3));
                try (UdpProtocol protocol = new UdpProtocol()) {
                    protocol.send(packet);
                }
                DatagramPacket received = new DatagramPacket(new byte[65_508], 65_508);
                receiver.receive(received);
                UdpPacket decoded = UdpPacketCodec.decode(Arrays.copyOfRange(received.getData(),
                    received.getOffset(), received.getOffset() + received.getLength()));
                assertArrayEquals(payload, decoded.getPayload());
                assertAddress(packet.getSource(), decoded.getSource());
                assertAddress(destination, decoded.getDestination());
                assertAddress(packet.getRespondTo(), decoded.getRespondTo());
                assertMessage(packet.getMessageId(), decoded.getMessageId());
                assertMessage(packet.getResponseFrom(), decoded.getResponseFrom());
                assertSame(payload, packet.getPayload());
                assertSame(destination, packet.getDestination());
            }
        }
    }

    @Test
    void rejectsMissingDataInvalidDestinationsAndOversizedPayload() {
        UdpProtocol protocol = new UdpProtocol();
        assertThrows(NullPointerException.class, () -> protocol.send(null));
        assertThrows(NullPointerException.class, () -> protocol.send(packet(null, new byte[0])));
        for (Address destination : new Address[] {new Address(null, 1234), new Address("", 1234),
            new Address("127.0.0.1", 0), new Address("127.0.0.1", -1),
            new Address("127.0.0.1", 65_536)}) {
            assertThrows(IllegalArgumentException.class, () -> protocol.send(packet(destination, new byte[0])));
        }
        assertThrows(IllegalArgumentException.class, () ->
            protocol.send(packet(new Address("127.0.0.1", 1234), new byte[65_508])));
    }

    @Test
    void reportsDestinationResolutionFailure() {
        assertThrows(UncheckedIOException.class, () ->
            new UdpProtocol().send(packet(new Address("invalid host name", 1234), new byte[0])));
    }

    @Test
    void preservesNullHeadersAndEnforcesEncodedSizeBoundary() {
        UdpPacket packet = packet(new Address("127.0.0.1", 1234), new byte[0]);
        int headerBytes = UdpPacketCodec.encode(packet).length;
        packet.setPayload(new byte[UdpPacketCodec.MAX_DATAGRAM_BYTES - headerBytes]);
        byte[] encoded = UdpPacketCodec.encode(packet);
        assertEquals(UdpPacketCodec.MAX_DATAGRAM_BYTES, encoded.length);
        UdpPacket decoded = UdpPacketCodec.decode(encoded);
        assertNull(decoded.getMessageId());
        assertNull(decoded.getResponseFrom());
        assertNull(decoded.getSource());
        assertNull(decoded.getRespondTo());
        assertArrayEquals(packet.getPayload(), decoded.getPayload());
        packet.setPayload(new byte[UdpPacketCodec.MAX_DATAGRAM_BYTES - headerBytes + 1]);
        assertThrows(IllegalArgumentException.class, () -> UdpPacketCodec.encode(packet));
        assertThrows(IllegalArgumentException.class, () -> new UdpProtocol().send(packet));
    }

    @Test
    void rejectsMalformedEnvelopes() {
        byte[] valid = UdpPacketCodec.encode(new UdpPacket());
        assertThrows(IllegalArgumentException.class, () -> UdpPacketCodec.decode(new byte[0]));
        assertThrows(IllegalArgumentException.class, () ->
            UdpPacketCodec.decode(Arrays.copyOf(valid, valid.length - 1)));
        assertThrows(IllegalArgumentException.class, () ->
            UdpPacketCodec.decode(Arrays.copyOf(valid, valid.length + 1)));
        byte[] flag = valid.clone();
        flag[4] = 2;
        assertThrows(IllegalArgumentException.class, () -> UdpPacketCodec.decode(flag));
        byte[] length = valid.clone();
        Arrays.fill(length, 9, 13, (byte) 0x7f);
        assertThrows(IllegalArgumentException.class, () -> UdpPacketCodec.decode(length));
        byte[] magic = valid.clone();
        magic[0] = 0;
        assertThrows(IllegalArgumentException.class, () -> UdpPacketCodec.decode(magic));
    }

    private static void assertAddress(Address expected, Address actual) {
        assertEquals(expected.ip(), actual.ip());
        assertEquals(expected.port(), actual.port());
    }

    private static void assertMessage(MessageId expected, MessageId actual) {
        assertAddress(expected.source(), actual.source());
        assertEquals(expected.id(), actual.id());
        assertEquals(expected.attempt(), actual.attempt());
        assertEquals(expected.part(), actual.part());
        assertEquals(expected.numParts(), actual.numParts());
    }
}
