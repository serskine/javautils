package javautils.protocol;

import java.net.SocketAddress;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.function.LongSupplier;

final class PacketAssembler<P> {
    static final int MAX_PENDING = 64;
    static final int MAX_BYTES = 16 * 1024 * 1024;
    static final int MAX_PARTS = 65_536;
    static final long EXPIRY_NANOS = 30_000_000_000L;

    private record Key(SocketAddress sender, String source, int port, int id, int attempt) {}

    private static final class Pending<P> {
        final PacketParser.Fragment<P> first;
        final String header;
        final long started;
        final Map<Integer, byte[]> parts = new HashMap<>();
        int bytes;

        Pending(PacketParser.Fragment<P> first, String header, long started) {
            this.first = first;
            this.header = header;
            this.started = started;
        }
    }

    private final PacketParser<P> parser;
    private final LongSupplier clock;
    private final Map<Key, Pending<P>> pending = new HashMap<>();
    private int bufferedBytes;

    PacketAssembler(PacketParser<P> parser, LongSupplier clock) {
        this.parser = parser;
        this.clock = clock;
    }

    synchronized void expire() {
        long now = clock.getAsLong();
        int expired = 0;
        Iterator<Pending<P>> iterator = pending.values().iterator();
        while (iterator.hasNext()) {
            Pending<P> message = iterator.next();
            if (now - message.started >= EXPIRY_NANOS) {
                bufferedBytes -= message.bytes;
                iterator.remove();
                expired++;
            }
        }
        if (expired != 0) {
            throw new IllegalStateException("Expired " + expired + " incomplete UDP message(s)");
        }
    }

    synchronized Optional<PacketParser.Fragment<P>> accept(PacketParser.Fragment<P> fragment, SocketAddress sender) {
        expire();
        MessageId id = fragment.packet().getMessageId();
        if (id.numParts() > MAX_PARTS || fragment.bytes().length > MAX_BYTES) {
            throw new IllegalArgumentException("UDP message exceeds reassembly limits");
        }
        Key key = new Key(sender, id.source().ip(), id.source().port(), id.id(), id.attempt());
        Pending<P> message = pending.get(key);
        String header = parser.describeFragment(normalize(fragment.packet()), new byte[0], fragment.hasPayload());
        if (message != null && !message.header.equals(header)) {
            remove(key, message);
            throw new IllegalArgumentException("Conflicting UDP message metadata");
        }
        if (id.numParts() == 1) {
            return Optional.of(fragment);
        }
        if (fragment.bytes().length == 0) {
            throw new IllegalArgumentException("Multipart payload fragments must not be empty");
        }
        if (message == null) {
            if (pending.size() >= MAX_PENDING) {
                throw new IllegalStateException("Too many incomplete UDP messages");
            }
            message = new Pending<>(fragment, header, clock.getAsLong());
        }
        byte[] previous = message.parts.get(id.part());
        if (previous != null) {
            if (!Arrays.equals(previous, fragment.bytes())) {
                remove(key, message);
                throw new IllegalArgumentException("Conflicting duplicate UDP message part");
            }
            return Optional.empty();
        }
        if (fragment.bytes().length > MAX_BYTES - bufferedBytes) {
            remove(key, message);
            throw new IllegalStateException("UDP reassembly byte limit exceeded");
        }
        pending.put(key, message);
        message.parts.put(id.part(), fragment.bytes());
        message.bytes += fragment.bytes().length;
        bufferedBytes += fragment.bytes().length;
        if (message.parts.size() != id.numParts()) {
            return Optional.empty();
        }
        remove(key, message);
        byte[] payload = new byte[message.bytes];
        int offset = 0;
        for (int part = 0; part < id.numParts(); part++) {
            byte[] bytes = message.parts.get(part);
            System.arraycopy(bytes, 0, payload, offset, bytes.length);
            offset += bytes.length;
        }
        return Optional.of(new PacketParser.Fragment<>(normalize(message.first.packet()), payload,
            fragment.hasPayload()));
    }

    private Packet<P> normalize(Packet<P> packet) {
        MessageId id = packet.getMessageId();
        Packet<P> normalized = new Packet<>();
        normalized.setMessageId(new MessageId(id.source(), id.id(), id.attempt(), 0, id.numParts()));
        normalized.setDestination(packet.getDestination());
        normalized.setRespondTo(packet.getRespondTo());
        normalized.setResponseFrom(packet.getResponseFrom());
        return normalized;
    }

    private void remove(Key key, Pending<P> message) {
        if (pending.remove(key) != null) {
            bufferedBytes -= message.bytes;
        }
    }

    synchronized void clear() {
        pending.clear();
        bufferedBytes = 0;
    }
}
