package javautils.protocol;

import javautils.parser.Parser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PacketParserTest {
    static final Address DESTINATION = new Address("127.0.0.1", 5678);
    static final Parser<String> TEXT = new Parser<>() {
        @Override
        public String parse(String input) {
            return input;
        }

        @Override
        public String describe(String element) {
            return element;
        }
    };

    private final PacketParser<String> parser = new PacketParser<>(TEXT);

    static Packet<String> packet(String payload) {
        return packetWithMetadata(new MessageId(new Address("127.0.0.1", 1234), 42, 2),
            DESTINATION, null, null, payload);
    }

    static <P> Packet<P> packetWithMetadata(MessageId messageId, Address destination,
            Address respondTo, MessageId responseFrom, P payload) {
        Packet<P> packet = new Packet<>();
        packet.setMessageId(messageId);
        packet.setDestination(destination);
        packet.setRespondTo(respondTo);
        packet.setResponseFrom(responseFrom);
        packet.setPayload(payload);
        return packet;
    }

    @Test
    void roundTripsAllMetadataAndArbitraryText() {
        Packet<String> expected = packetWithMetadata(
            new MessageId(new Address("::1", 65535), 123, 4, 2, 5),
            DESTINATION,
            new Address("198.51.100.2", 5678),
            new MessageId(new Address("192.0.2.1", 0), -456, 7, 1, 3),
            "a|b\n\u00e9\uD83D\uDE00");
        String encoded = parser.describe(expected);
        Packet<String> actual = parser.parse(encoded);

        assertMessage(expected.getMessageId(), actual.getMessageId());
        assertMessage(expected.responseFrom().orElseThrow(), actual.responseFrom().orElseThrow());
        assertAddress(expected.respondTo().orElseThrow(), actual.respondTo().orElseThrow());
        assertEquals(expected.getPayload(), actual.getPayload());
        assertEquals(encoded, parser.describe(actual));
    }

    @Test
    void roundTripsAbsentMetadataAndEmptyPayload() {
        Packet<String> actual = parser.parse(parser.describe(packet("")));
        assertMessage(packet("").getMessageId(), actual.getMessageId());
        assertTrue(actual.responseFrom().isEmpty());
        assertEquals("", actual.payload().orElseThrow());
        assertAddress(DESTINATION, actual.getDestination());
    }

    @Test
    void roundTripsRequiredDestinationAndRejectsP1() {
        Packet<String> expected = packetWithMetadata(packet("").getMessageId(),
            new Address("::1", 5678), null, null, "text");
        String encoded = parser.describe(expected);
        assertTrue(encoded.startsWith("P4|"));
        assertEquals(18, encoded.split("\\|", -1).length);
        assertAddress(expected.getDestination(), parser.parse(encoded).getDestination());
        assertEquals(encoded, parser.describe(parser.parse(encoded)));
        assertTrue(parser.describe(packet("text")).startsWith("P4|"));
        for (int index : new int[] {12, 13}) {
            assertThrows(IllegalArgumentException.class, () -> parser.parse(field(encoded, index, "")));
        }
        assertThrows(IllegalArgumentException.class, () -> parser.parse(field(encoded, 13, "65536")));
        assertThrows(IllegalArgumentException.class, () -> parser.parse(field(encoded, 12, "_w")));
        assertThrows(IllegalArgumentException.class, () -> parser.parse(field(encoded, 0, "P1")));
        String[] fields = encoded.split("\\|", -1);
        String legacy = "P1|" + String.join("|", java.util.Arrays.copyOfRange(fields, 1, 12));
        assertThrows(IllegalArgumentException.class, () -> parser.parse(legacy));
    }

    @Test
    void distinguishesAbsentPayloadFromPresentEmptyString() {
        String absent = parser.describe(packet(null));
        String empty = parser.describe(packet(""));
        assertTrue(absent.startsWith("P5|"));
        assertTrue(empty.startsWith("P4|"));
        assertTrue(parser.parse(absent).payload().isEmpty());
        assertEquals("", parser.parse(empty).payload().orElseThrow());
        assertEquals(absent, parser.describe(parser.parse(absent)));
        assertThrows(IllegalArgumentException.class, () -> parser.parse(field(absent, 11, "eA")));
    }

    @Test
    void bypassesPayloadParserWhenPayloadIsAbsent() {
        Parser<String> noPayloadParser = new Parser<>() {
            public String parse(String input) { throw new AssertionError("parse must not be called"); }
            public String describe(String element) { throw new AssertionError("describe must not be called"); }
        };
        PacketParser<String> noPayload = new PacketParser<>(noPayloadParser);
        assertTrue(noPayload.parse(noPayload.describe(packet(null))).payload().isEmpty());
    }

    @Test
    void rejectsNullParserResultsForPresentPayloads() {
        Parser<String> nullParser = new Parser<>() {
            public String parse(String input) { return null; }
            public String describe(String element) { return null; }
        };
        PacketParser<String> nullResults = new PacketParser<>(nullParser);
        assertThrows(NullPointerException.class, () -> nullResults.describe(packet("present")));
        assertThrows(NullPointerException.class, () -> nullResults.parse(parser.describe(packet(""))));
    }

    @Test
    void delegatesBothDirectionsToPayloadParser() {
        Parser<Integer> integerParser = new Parser<>() {
            @Override
            public Integer parse(String input) {
                return Integer.parseInt(input.substring("number:".length()));
            }

            @Override
            public String describe(Integer element) {
                return "number:" + element;
            }
        };
        PacketParser<Integer> integers = new PacketParser<>(integerParser);
        Packet<Integer> packet = packetWithMetadata(packet("").getMessageId(), DESTINATION, null, null, 789);
        assertEquals(789, integers.parse(integers.describe(packet)).payload().orElseThrow());
    }

    @Test
    void rejectsMalformedEnvelopeAndMetadata() {
        String valid = parser.describe(packet("payload"));
        assertThrows(IllegalArgumentException.class, () -> parser.parse(""));
        assertThrows(IllegalArgumentException.class, () -> parser.parse(valid.replace("P4|", "P6|")));
        assertThrows(IllegalArgumentException.class, () -> parser.parse(valid + "|extra"));
        assertThrows(IllegalArgumentException.class, () -> parser.parse("P1|"));
        for (int index : new int[] {1, 2, 3, 4}) {
            assertThrows(IllegalArgumentException.class, () -> parser.parse(field(valid, index, "")));
        }
        for (String port : new String[] {"-1", "65536", "NaN", "2147483648"}) {
            assertThrows(IllegalArgumentException.class, () -> parser.parse(field(valid, 2, port)));
        }
        for (int index : new int[] {1, 11}) {
            assertThrows(IllegalArgumentException.class, () -> parser.parse(field(valid, index, "!")));
            // _w is Base64url for a lone 0xff byte, which is not valid UTF-8.
            assertThrows(IllegalArgumentException.class, () -> parser.parse(field(valid, index, "_w")));
        }
        for (int index : new int[] {5, 6, 7, 8, 9, 10}) {
            assertThrows(IllegalArgumentException.class, () -> parser.parse(field(valid, index, "1")));
        }
        assertThrows(IllegalArgumentException.class, () -> parser.parse(field(valid, 3, "2147483648")));
        assertThrows(IllegalArgumentException.class, () -> parser.parse(field(valid, 2, "\u0661")));
        String full = parser.describe(packetWithMetadata(packet("").getMessageId(), DESTINATION,
            new Address("127.0.0.1", 1234), packet("").getMessageId(), "text"));
        for (int index : new int[] {5, 6, 7, 8, 9, 10}) {
            assertThrows(IllegalArgumentException.class, () -> parser.parse(field(full, index, "")));
        }
    }

    @Test
    void rejectsInvalidMetadataAndUnicodeOnEncoding() {
        assertThrows(IllegalArgumentException.class, () ->
            parser.describe(packetWithMetadata(null, DESTINATION, null, null, "text")));
        assertThrows(IllegalArgumentException.class, () ->
            parser.describe(packetWithMetadata(packet("").getMessageId(), null, null, null, "text")));
        assertThrows(IllegalArgumentException.class, () ->
            parser.describe(packetWithMetadata(new MessageId(null, 1, 0), DESTINATION, null, null, "text")));
        for (int port : new int[] {-1, 65536}) {
            assertThrows(IllegalArgumentException.class, () -> parser.describe(packetWithMetadata(
                new MessageId(new Address("127.0.0.1", port), 1, 0), DESTINATION, null, null, "text")));
        }
        assertThrows(IllegalArgumentException.class, () -> parser.describe(packetWithMetadata(
            new MessageId(new Address("", 1), 1, 0), DESTINATION, null, null, "text")));
        assertThrows(IllegalArgumentException.class, () -> parser.describe(packet("\uD800")));
        assertThrows(NullPointerException.class, () -> new PacketParser<>(null));
    }

    @Test
    void enforcesExactEncodedDatagramSizeBoundary() {
        String atLimit = envelopeOfSize(PacketParser.MAX_DATAGRAM_BYTES);
        assertEquals(PacketParser.MAX_DATAGRAM_BYTES, atLimit.length());
        assertEquals(atLimit, parser.describe(parser.parse(atLimit)));
        String tooLarge = envelopeOfSize(PacketParser.MAX_DATAGRAM_BYTES + 1);
        assertThrows(IllegalArgumentException.class, () -> parser.parse(tooLarge));
        Packet<String> oversized = packet("x".repeat(PacketParser.MAX_DATAGRAM_BYTES));
        assertThrows(IllegalArgumentException.class, () -> parser.describe(oversized));
    }

    @Test
    void validatesZeroBasedPartsAndLegacyDefaults() {
        MessageId single = new MessageId(DESTINATION, 1, 0);
        assertEquals(0, single.part());
        assertEquals(1, single.numParts());
        for (int[] parts : new int[][] {{-1, 2}, {0, 0}, {0, -1}, {2, 2}}) {
            assertThrows(IllegalArgumentException.class, () ->
                new MessageId(DESTINATION, 1, 0, parts[0], parts[1]));
        }
        String valid = parser.describe(packet("text"));
        for (int[] parts : new int[][] {{-1, 2}, {0, 0}, {2, 2}}) {
            assertThrows(IllegalArgumentException.class, () -> parser.parse(
                field(field(valid, 14, Integer.toString(parts[0])), 15, Integer.toString(parts[1]))));
        }
        assertThrows(IllegalArgumentException.class, () -> parser.parse(field(valid, 14, "")));
        assertThrows(IllegalArgumentException.class, () -> parser.parse(field(valid, 15, "2147483648")));
        assertThrows(IllegalArgumentException.class, () -> parser.parse(field(valid, 16, "0")));
        assertThrows(IllegalArgumentException.class, () -> parser.parse(
            field(field(valid, 15, "2"), 11, "")));
        assertThrows(IllegalArgumentException.class, () -> parser.describe(
            packetWithMetadata(new MessageId(DESTINATION, 1, 0, 0, 2), DESTINATION, null, null, "")));
        assertThrows(IllegalArgumentException.class, () -> parser.parse(
            field(parser.describe(packet(null)), 15, "2")));
        String[] fields = valid.split("\\|", -1);
        String legacy = "P2|" + String.join("|", java.util.Arrays.copyOfRange(fields, 1, 14));
        Packet<String> old = parser.parse(legacy);
        assertMessage(single, new MessageId(DESTINATION, 1, 0,
            old.getMessageId().part(), old.getMessageId().numParts()));
        assertEquals("text", old.payload().orElseThrow());
        String absentLegacy = legacy.replace("P2|", "P3|");
        absentLegacy = field(absentLegacy, 11, "");
        assertTrue(parser.parse(absentLegacy).payload().isEmpty());
    }

    static String envelopeOfSize(int size) {
        PacketParser<String> parser = new PacketParser<>(TEXT);
        String prefix = parser.describe(packet(""));
        int encodedLength = size - prefix.length();
        if (encodedLength % 4 == 1) {
            prefix = field(prefix, 3, "123");
            encodedLength = size - prefix.length();
        }
        int remainder = encodedLength % 4;
        int payloadLength = encodedLength / 4 * 3 + (remainder == 2 ? 1 : remainder == 3 ? 2 : 0);
        String payload = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString("x".repeat(payloadLength).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String envelope = field(prefix, 11, payload);
        assertEquals(size, envelope.length());
        return envelope;
    }

    private static String field(String envelope, int index, String value) {
        String[] fields = envelope.split("\\|", -1);
        fields[index] = value;
        return String.join("|", fields);
    }

    static void assertMessage(MessageId expected, MessageId actual) {
        assertAddress(expected.source(), actual.source());
        assertEquals(expected.id(), actual.id());
        assertEquals(expected.attempt(), actual.attempt());
        assertEquals(expected.part(), actual.part());
        assertEquals(expected.numParts(), actual.numParts());
    }

    static void assertAddress(Address expected, Address actual) {
        assertEquals(expected.ip(), actual.ip());
        assertEquals(expected.port(), actual.port());
    }
}
