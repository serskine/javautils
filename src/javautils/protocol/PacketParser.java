package javautils.protocol;

import javautils.parser.Parser;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;

/**
 * Encodes packets as P4 (payload present) or P5 (payload absent) text envelopes.
 * The supplied parser defines the payload's string representation.
 *
 * @param <Payload> the payload type
 */
public final class PacketParser<Payload> implements Parser<Packet<Payload>> {
    public static final int MAX_DATAGRAM_BYTES = 65_507;

    private final Parser<Payload> payloadParser;

    public PacketParser(final Parser<Payload> payloadParser) {
        this.payloadParser = Objects.requireNonNull(payloadParser, "payloadParser");
    }

    @Override
    public String describe(final Packet<Payload> packet) {
        Objects.requireNonNull(packet, "packet");
        if (packet.getMessageId() == null) {
            throw new IllegalArgumentException("Packet message ID is required");
        }
        byte[] payload = describePayload(packet);
        if (packet.getMessageId().numParts() > 1 && payload.length == 0) {
            throw new IllegalArgumentException("Multipart payload fragments must not be empty");
        }
        return describeFragment(packet, payload, packet.payload().isPresent());
    }

    byte[] describePayload(Packet<Payload> packet) {
        return packet.payload().map(payload -> encodeUtf8(Objects.requireNonNull(
            payloadParser.describe(payload), "payload description"))).orElseGet(() -> new byte[0]);
    }

    String describeFragment(Packet<Payload> packet, byte[] payload, boolean hasPayload) {
        if (!hasPayload && (payload.length != 0 || packet.getMessageId().numParts() != 1)) {
            throw new IllegalArgumentException("Absent payloads must use a single empty part");
        }
        String[] fields = new String[18];
        Arrays.fill(fields, "");
        fields[0] = hasPayload ? "P4" : "P5";
        writeMessage(fields, 1, packet.getMessageId());
        if (packet.getResponseFrom() != null) {
            writeMessage(fields, 5, packet.getResponseFrom());
        }
        packet.respondTo().ifPresent(address -> writeAddress(fields, 9, address));
        fields[11] = Base64.getUrlEncoder().withoutPadding().encodeToString(payload);
        writeAddress(fields, 12, packet.getDestination());
        fields[14] = Integer.toString(packet.getMessageId().part());
        fields[15] = Integer.toString(packet.getMessageId().numParts());
        if (packet.getResponseFrom() != null) {
            fields[16] = Integer.toString(packet.getResponseFrom().part());
            fields[17] = Integer.toString(packet.getResponseFrom().numParts());
        }
        String envelope = String.join("|", fields);
        // Every encoded field is ASCII, so character count equals UTF-8 byte count.
        if (envelope.length() > MAX_DATAGRAM_BYTES) {
            throw new IllegalArgumentException("Packet exceeds the UDP datagram size limit");
        }
        return envelope;
    }

    @Override
    public Packet<Payload> parse(final String input) {
        return parsePayload(parseFragment(input));
    }

    record Fragment<P>(Packet<P> packet, byte[] bytes, boolean hasPayload) {}

    Packet<Payload> parsePayload(Fragment<Payload> fragment) {
        Packet<Payload> packet = fragment.packet();
        Payload payload = fragment.hasPayload() ? Objects.requireNonNull(
            payloadParser.parse(decodeUtf8(fragment.bytes(), 0, fragment.bytes().length)), "parsed payload") : null;
        packet.setPayload(payload);
        return packet;
    }

    Fragment<Payload> parseFragment(final String input) {
        Objects.requireNonNull(input, "input");
        if (input.length() > MAX_DATAGRAM_BYTES) {
            throw new IllegalArgumentException("Packet exceeds the UDP datagram size limit");
        }
        for (int i = 0; i < input.length(); i++) {
            if (input.charAt(i) > 127) {
                throw new IllegalArgumentException("Packet envelope must contain only ASCII");
            }
        }
        String[] fields = input.split("\\|", -1);
        boolean legacy = fields.length == 14 && ("P2".equals(fields[0]) || "P3".equals(fields[0]));
        if (!legacy && !(fields.length == 18 && ("P4".equals(fields[0]) || "P5".equals(fields[0])))) {
            throw new IllegalArgumentException("Invalid packet envelope");
        }
        boolean hasPayload = "P2".equals(fields[0]) || "P4".equals(fields[0]);
        if (!hasPayload && !fields[11].isEmpty()) {
            throw new IllegalArgumentException("Payload must be empty in a payload-absent envelope");
        }
        MessageId message = readMessage(fields, 1);
        MessageId response = allEmpty(fields, 5, 4) ? null : readMessage(fields, 5);
        Address reply = allEmpty(fields, 9, 2) ? null : readAddress(fields, 9);
        Address destination = readAddress(fields, 12);
        if (!legacy) {
            message = withParts(message, fields[14], fields[15]);
            if (response != null) {
                response = withParts(response, fields[16], fields[17]);
            } else if (!allEmpty(fields, 16, 2)) {
                throw new IllegalArgumentException("Response part fields require a response ID");
            }
        }
        if (!hasPayload && message.numParts() != 1) {
            throw new IllegalArgumentException("Absent payloads must use a single part");
        }
        byte[] payload = Base64.getUrlDecoder().decode(fields[11]);
        if (message.numParts() > 1 && payload.length == 0) {
            throw new IllegalArgumentException("Multipart payload fragments must not be empty");
        }
        Packet<Payload> packet = new Packet<>();
        packet.setMessageId(message);
        packet.setDestination(destination);
        packet.setRespondTo(reply);
        packet.setResponseFrom(response);
        return new Fragment<>(packet, payload, hasPayload);
    }

    private static MessageId withParts(MessageId message, String part, String count) {
        return new MessageId(message.source(), message.id(), message.attempt(),
            Integer.parseInt(part), Integer.parseInt(count));
    }

    private static void writeMessage(String[] fields, int offset, MessageId message) {
        if (message == null) {
            throw new IllegalArgumentException("Packet message ID is required");
        }
        writeAddress(fields, offset, message.source());
        fields[offset + 2] = Integer.toString(message.id());
        fields[offset + 3] = Integer.toString(message.attempt());
    }

    private static void writeAddress(String[] fields, int offset, Address address) {
        if (address == null || address.ip() == null || address.ip().isEmpty()) {
            throw new IllegalArgumentException("Packet address is required");
        }
        validatePort(address.port());
        fields[offset] = encodeText(address.ip());
        fields[offset + 1] = Integer.toString(address.port());
    }

    private static MessageId readMessage(String[] fields, int offset) {
        return new MessageId(readAddress(fields, offset),
            Integer.parseInt(fields[offset + 2]), Integer.parseInt(fields[offset + 3]));
    }

    private static Address readAddress(String[] fields, int offset) {
        String ip = decodeText(fields[offset]);
        if (ip.isEmpty()) {
            throw new IllegalArgumentException("Packet address is required");
        }
        int port = Integer.parseInt(fields[offset + 1]);
        validatePort(port);
        return new Address(ip, port);
    }

    private static void validatePort(int port) {
        if (port < 0 || port > 65_535) {
            throw new IllegalArgumentException("Packet port must be between 0 and 65535");
        }
    }

    private static boolean allEmpty(String[] fields, int offset, int count) {
        for (int i = offset; i < offset + count; i++) {
            if (!fields[i].isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private static String encodeText(String text) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(encodeUtf8(text));
    }

    private static byte[] encodeUtf8(String text) {
        try {
            ByteBuffer bytes = StandardCharsets.UTF_8.newEncoder().encode(CharBuffer.wrap(text));
            byte[] encoded = new byte[bytes.remaining()];
            bytes.get(encoded);
            return encoded;
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("Packet text is not valid Unicode", e);
        }
    }

    private static String decodeText(String text) {
        byte[] bytes = Base64.getUrlDecoder().decode(text);
        return decodeUtf8(bytes, 0, bytes.length);
    }

    static String decodeUtf8(byte[] bytes, int offset, int length) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                .decode(ByteBuffer.wrap(bytes, offset, length)).toString();
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("Packet contains invalid UTF-8", e);
        }
    }
}
