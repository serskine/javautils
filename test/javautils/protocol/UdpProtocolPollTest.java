package javautils.protocol;

import javautils.protocol.udp.UdpPacket;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.UncheckedIOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.Arrays;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(10)
class UdpProtocolPollTest {
    private static int freePort() throws Exception {
        try (DatagramSocket socket = new DatagramSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private static UdpPacket request(DatagramSocket server, int replyPort, int id) {
        UdpPacket packet = new UdpPacket();
        packet.setDestination(new Address("127.0.0.1", server.getLocalPort()));
        packet.setRespondTo(new Address("127.0.0.1", replyPort));
        packet.setMessageId(new MessageId(new Address("127.0.0.1", replyPort), id, 2, 1, 3));
        packet.setPayload(new byte[] {1});
        return packet;
    }

    private static UdpPacket receive(DatagramSocket socket) throws Exception {
        socket.setSoTimeout(2000);
        DatagramPacket datagram = new DatagramPacket(new byte[65508], 65508);
        socket.receive(datagram);
        return UdpPacketCodec.decode(Arrays.copyOf(datagram.getData(), datagram.getLength()));
    }

    private static void reply(DatagramSocket server, int port, MessageId responseFrom) throws Exception {
        UdpPacket packet = new UdpPacket();
        packet.setResponseFrom(responseFrom);
        packet.setDestination(new Address("127.0.0.1", port));
        packet.setPayload(new byte[] {42});
        byte[] bytes = UdpPacketCodec.encode(packet);
        server.send(new DatagramPacket(bytes, bytes.length, InetAddress.getLoopbackAddress(), port));
    }

    @Test
    void buffersImmediateReplyMatchesDecodedIdAndRemovesRequest() throws Exception {
        try (DatagramSocket server = new DatagramSocket(0); UdpProtocol protocol = new UdpProtocol()) {
            int port = freePort();
            UdpPacket request = request(server, port, 1);
            protocol.send(request);
            UdpPacket decoded = receive(server);
            assertThrows(IllegalArgumentException.class, () -> protocol.send(request));
            reply(server, port, decoded.getMessageId());
            UdpPacket result = protocol.poll().orElseThrow();
            assertArrayEquals(new byte[] {42}, result.getPayload());
            // The removed request can be registered again with the same ID.
            protocol.send(request);
            receive(server);
            reply(server, port, decoded.getMessageId());
            assertTrue(protocol.poll().isPresent());
            reply(server, port, decoded.getMessageId());
            assertTrue(protocol.poll().isEmpty());
        }
    }

    @Test
    void pollsMultiplePortsAndIgnoresUnmatchedPartsAttemptsAndWrongPort() throws Exception {
        try (DatagramSocket server = new DatagramSocket(0); UdpProtocol protocol = new UdpProtocol(120)) {
            int a = freePort();
            UdpPacket first = request(server, a, 1);
            protocol.send(first);
            receive(server);
            int b = freePort();
            UdpPacket second = request(server, b, 2);
            protocol.send(second);
            receive(server);
            reply(server, a, second.getMessageId());
            reply(server, a, new MessageId(first.getMessageId().source(), 1, 3, 1, 3));
            reply(server, a, new MessageId(first.getMessageId().source(), 1, 2, 0, 3));
            reply(server, a, null);
            reply(server, b, second.getMessageId());
            assertEquals(2, protocol.poll().orElseThrow().getResponseFrom().id());
            reply(server, a, first.getMessageId());
            assertEquals(1, protocol.poll().orElseThrow().getResponseFrom().id());
            long start = System.nanoTime();
            assertTrue(protocol.poll().isEmpty());
            long elapsed = (System.nanoTime() - start) / 1_000_000;
            assertTrue(elapsed >= 80, "Must wait for the configured timeout");
            assertTrue(elapsed < 1000, "Timeout applies across ports, not per port");
        }
    }

    @Test
    void runHandlesMatchedPacketOnceAndClosureReleasesPort() throws Exception {
        AtomicInteger handled = new AtomicInteger();
        try (DatagramSocket server = new DatagramSocket(0); UdpProtocol protocol = new UdpProtocol() {
            @Override
            protected void onReceive(UdpPacket packet) {
                handled.incrementAndGet();
                close();
            }
        }) {
            int port = freePort();
            UdpPacket request = request(server, port, 1);
            protocol.send(request);
            receive(server);
            reply(server, port, request.getMessageId());
            protocol.run();
            assertEquals(1, handled.get());
            assertTrue(protocol.isDone());
            assertTrue(protocol.poll().isEmpty());
            try (DatagramSocket rebound = new DatagramSocket(port)) {
                assertEquals(port, rebound.getLocalPort());
            }
            assertThrows(IllegalStateException.class, () -> protocol.send(request));
        }
    }

    @Test
    void malformedResponseThrowsWithoutRemovingPendingRequest() throws Exception {
        try (DatagramSocket server = new DatagramSocket(0); UdpProtocol protocol = new UdpProtocol()) {
            int port = freePort();
            UdpPacket request = request(server, port, 1);
            protocol.send(request);
            receive(server);
            server.send(new DatagramPacket(new byte[] {0}, 1, InetAddress.getLoopbackAddress(), port));
            assertThrows(IllegalArgumentException.class, protocol::poll);
            reply(server, port, request.getMessageId());
            assertTrue(protocol.poll().isPresent());
        }
    }

    @Test
    void rejectsInvalidTimeoutAndReportsBindFailureBeforeSending() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> new UdpProtocol(0));
        try (DatagramSocket server = new DatagramSocket(0);
             DatagramSocket occupied = new DatagramSocket(0);
             UdpProtocol protocol = new UdpProtocol()) {
            assertThrows(UncheckedIOException.class, () ->
                protocol.send(request(server, occupied.getLocalPort(), 1)));
            UdpPacket missingId = request(server, freePort(), 1);
            missingId.setMessageId(null);
            assertThrows(NullPointerException.class, () -> protocol.send(missingId));
        }
    }

    @Test
    void closeUnblocksPollWithNoReplyPorts() throws Exception {
        UdpProtocol protocol = new UdpProtocol(5000);
        java.util.concurrent.CompletableFuture<Optional<UdpPacket>> result =
            java.util.concurrent.CompletableFuture.supplyAsync(protocol::poll);
        try {
            protocol.close();
            assertTrue(result.get(2, java.util.concurrent.TimeUnit.SECONDS).isEmpty());
        } finally {
            protocol.close();
        }
    }

    @Test
    void correlatesSeveralRequestsOnOnePortAndDoesNotRegisterFailedSend() throws Exception {
        try (DatagramSocket server = new DatagramSocket(0); UdpProtocol protocol = new UdpProtocol()) {
            int port = freePort();
            UdpPacket first = request(server, port, 1);
            UdpPacket second = request(server, port, 2);
            protocol.send(first);
            receive(server);
            protocol.send(second);
            receive(server);
            reply(server, port, new MessageId(new Address("192.0.2.1", port), 2, 2, 1, 3));
            reply(server, port, second.getMessageId());
            assertEquals(2, protocol.poll().orElseThrow().getResponseFrom().id());
            reply(server, port, first.getMessageId());
            assertEquals(1, protocol.poll().orElseThrow().getResponseFrom().id());

            UdpPacket failed = request(server, port, 3);
            failed.setDestination(new Address("invalid host name", server.getLocalPort()));
            assertThrows(UncheckedIOException.class, () -> protocol.send(failed));
            reply(server, port, failed.getMessageId());
            assertTrue(protocol.poll().isEmpty());
            failed.setDestination(new Address("127.0.0.1", server.getLocalPort()));
            protocol.send(failed);
            receive(server);
            reply(server, port, failed.getMessageId());
            assertTrue(protocol.poll().isPresent());
        }
    }
}
