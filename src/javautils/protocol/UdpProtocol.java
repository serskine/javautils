package javautils.protocol;

import javautils.factory.KeyGen;
import javautils.protocol.udp.UdpPacket;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.util.*;

public class UdpProtocol extends Protocol<UdpPacket> implements AutoCloseable {

    private Map<UdpPacket, Date> awaitingMap = new HashMap<>();
    private final Map<Integer, DatagramChannel> replyChannels = new HashMap<>();
    private final Object lock = new Object();
    private final Selector selector;
    private final int pollTimeoutMillis;
    private volatile boolean closed;

    public UdpProtocol() {
        this(100);
    }

    public UdpProtocol(int pollTimeoutMillis) {
        if (pollTimeoutMillis < 1) {
            throw new IllegalArgumentException("Poll timeout must be positive");
        }
        this.pollTimeoutMillis = pollTimeoutMillis;
        try {
            selector = Selector.open();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot create UDP reply selector", e);
        }
    }

    /**
     * Waits up to the configured total timeout across all retained reply ports.
     * Returns a matched response and removes its original request. The run loop
     * invokes onReceive; this method does not invoke the handler itself.
     */
    @Override
    protected Optional<UdpPacket> poll() {
        final long deadline = System.nanoTime() + pollTimeoutMillis * 1_000_000L;
        final ByteBuffer buffer = ByteBuffer.allocate(UdpPacketCodec.MAX_DATAGRAM_BYTES + 1);
        try {
            while (!closed) {
                final long remaining = deadline - System.nanoTime();
                if (remaining <= 0) {
                    return Optional.empty();
                }
                selector.select(Math.max(1, (remaining + 999_999) / 1_000_000));
                synchronized (lock) {
                    if (closed) {
                        return Optional.empty();
                    }
                    final Iterator<SelectionKey> keys = selector.selectedKeys().iterator();
                    while (keys.hasNext()) {
                        if (System.nanoTime() >= deadline) {
                            return Optional.empty();
                        }
                        final SelectionKey key = keys.next();
                        keys.remove();
                        if (!key.isValid() || !key.isReadable()) {
                            continue;
                        }
                        final DatagramChannel channel = (DatagramChannel) key.channel();
                        buffer.clear();
                        if (channel.receive(buffer) == null) {
                            continue;
                        }
                        if (buffer.position() > UdpPacketCodec.MAX_DATAGRAM_BYTES) {
                            throw new IllegalArgumentException("Encoded UDP packet exceeds 65507 bytes");
                        }
                        final UdpPacket response = UdpPacketCodec.decode(
                            Arrays.copyOf(buffer.array(), buffer.position()));
                        final Iterator<UdpPacket> requests = awaitingMap.keySet().iterator();
                        while (requests.hasNext()) {
                            final UdpPacket request = requests.next();
                            if (request.getRespondTo().port() == channel.socket().getLocalPort()
                                && sameMessage(request.getMessageId(), response.getResponseFrom())) {
                                requests.remove();
                                return Optional.of(response);
                            }
                        }
                        javautils.Logger.warn("Ignoring UDP response without a matching pending request");
                    }
                }
            }
            return Optional.empty();
        } catch (java.nio.channels.ClosedSelectorException e) {
            if (closed) {
                return Optional.empty();
            }
            throw e;
        } catch (IOException e) {
            if (closed) {
                return Optional.empty();
            }
            throw new UncheckedIOException("Cannot receive UDP response", e);
        }
    }

    /**
     * Sends all packet fields in one UDP1 datagram using a temporary socket.
     * The actual socket source port is ephemeral; header addresses are preserved.
     *
     * @param udpPacket the packet with a destination
     * @throws IllegalArgumentException if the destination or encoded size is invalid
     * @throws UncheckedIOException if resolving the destination or sending fails
     */
    @Override
    protected void send(UdpPacket udpPacket) {
        Objects.requireNonNull(udpPacket, "udpPacket");
        final Address destination = Objects.requireNonNull(udpPacket.getDestination(), "destination");

        if (destination.ip() == null || destination.ip().isEmpty()
            || destination.port() < 1 || destination.port() > 65_535) {
            throw new IllegalArgumentException("Destination requires a host and port between 1 and 65535");
        }
        final byte[] encodedPacket = UdpPacketCodec.encode(udpPacket);
        synchronized (lock) {
            if (closed) {
                throw new IllegalStateException("UDP protocol is closed");
            }
            final Address reply = udpPacket.getRespondTo();
            if (reply != null) {
                if (reply.ip() == null || reply.ip().isEmpty() || reply.port() < 1 || reply.port() > 65_535) {
                    throw new IllegalArgumentException("Reply address requires a host and port between 1 and 65535");
                }
                Objects.requireNonNull(udpPacket.getMessageId(), "messageId required for replies");
                for (UdpPacket pending : awaitingMap.keySet()) {
                    if (sameMessage(pending.getMessageId(), udpPacket.getMessageId())) {
                        throw new IllegalArgumentException("A request with this message ID is already pending");
                    }
                }
            }
            try {
                if (reply != null && !replyChannels.containsKey(reply.port())) {
                    final DatagramChannel channel = DatagramChannel.open();
                    try {
                        channel.configureBlocking(false);
                        channel.bind(new InetSocketAddress(reply.port()));
                        selector.wakeup();
                        channel.register(selector, SelectionKey.OP_READ);
                        replyChannels.put(reply.port(), channel);
                        selector.wakeup();
                    } catch (IOException | RuntimeException e) {
                        try {
                            channel.close();
                        } catch (IOException closeError) {
                            e.addSuppressed(closeError);
                        }
                        throw e;
                    }
                }
                final InetAddress address = InetAddress.getByName(destination.ip());
                final DatagramPacket datagram = new DatagramPacket(
                    encodedPacket, encodedPacket.length, address, destination.port());
                try (final DatagramSocket socket = new DatagramSocket()) {
                    socket.send(datagram);
                }
                if (reply != null) {
                    awaitingMap.put(udpPacket, new Date());
                }
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot send UDP datagram", e);
            }
        }
    }

    private static boolean sameMessage(MessageId a, MessageId b) {
        if (a == null || b == null) {
            return false;
        }
        final Address first = a.source();
        final Address second = b.source();
        return a.id() == b.id() && a.attempt() == b.attempt()
            && a.part() == b.part() && a.numParts() == b.numParts()
            && (first == null ? second == null : second != null
                && first.port() == second.port() && Objects.equals(first.ip(), second.ip()));
    }

    @Override
    protected boolean isDone() {
        return closed;
    }

    @Override
    protected void onReceive(UdpPacket udpPacket) {

    }

    @Override
    public void close() {
        synchronized (lock) {
            if (closed) {
                return;
            }
            closed = true;
            IOException failure = null;
            for (DatagramChannel channel : replyChannels.values()) {
                try {
                    channel.close();
                } catch (IOException e) {
                    if (failure == null) {
                        failure = e;
                    } else {
                        failure.addSuppressed(e);
                    }
                }
            }
            replyChannels.clear();
            awaitingMap.clear();
            try {
                selector.close();
            } catch (IOException e) {
                if (failure == null) {
                    failure = e;
                } else {
                    failure.addSuppressed(e);
                }
            }
            if (failure != null) {
                throw new UncheckedIOException("Cannot close UDP reply listeners", failure);
            }
        }
    }
}
