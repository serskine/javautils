package javautils.protocol;

import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicLong;

import static javautils.protocol.PacketParserTest.*;
import static org.junit.jupiter.api.Assertions.*;

class PacketAssemblerTest {
    private final PacketParser<String> parser = new PacketParser<>(TEXT);
    private final AtomicLong clock = new AtomicLong();
    private final PacketAssembler<String> assembler = new PacketAssembler<>(parser, clock::get);
    private final InetSocketAddress sender = new InetSocketAddress("127.0.0.1", 1234);

    private PacketParser.Fragment<String> fragment(int id, int attempt, int part, int count, byte[] bytes) {
        return new PacketParser.Fragment<>(packetWithMetadata(
            new MessageId(DESTINATION, id, attempt, part, count), DESTINATION, null, null, null), bytes, true);
    }

    private PacketParser.Fragment<String> fragment(int id, int part, int count, String text) {
        return fragment(id, 0, part, count, text.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void reassemblesReorderedPartsAndIgnoresIdenticalDuplicates() {
        byte[] utf8 = "\u00e9".getBytes(StandardCharsets.UTF_8);
        assertTrue(assembler.accept(fragment(1, 0, 1, 2, new byte[] {utf8[1]}), sender).isEmpty());
        assertTrue(assembler.accept(fragment(1, 0, 1, 2, new byte[] {utf8[1]}), sender).isEmpty());
        Packet<String> complete = parser.parsePayload(assembler.accept(
            fragment(1, 0, 0, 2, new byte[] {utf8[0]}), sender).orElseThrow());
        assertEquals("\u00e9", complete.payload().orElseThrow());
        assertEquals(0, complete.getMessageId().part());
        assertEquals(2, complete.getMessageId().numParts());
    }

    @Test
    void separatesMessagesByIdAttemptAndActualSender() {
        InetSocketAddress otherSender = new InetSocketAddress("127.0.0.1", 4321);
        assembler.accept(fragment(1, 0, 2, "a"), sender);
        assembler.accept(fragment(2, 0, 2, "b"), sender);
        assembler.accept(fragment(1, 1, 0, 2, new byte[] {'c'}), sender);
        assembler.accept(fragment(1, 0, 2, "d"), otherSender);
        assertEquals("aA", parser.parsePayload(assembler.accept(
            fragment(1, 1, 2, "A"), sender).orElseThrow()).payload().orElseThrow());
        assertEquals("bB", parser.parsePayload(assembler.accept(
            fragment(2, 1, 2, "B"), sender).orElseThrow()).payload().orElseThrow());
        assertEquals("cC", parser.parsePayload(assembler.accept(
            fragment(1, 1, 1, 2, new byte[] {'C'}), sender).orElseThrow()).payload().orElseThrow());
        assertEquals("dD", parser.parsePayload(assembler.accept(
            fragment(1, 1, 2, "D"), otherSender).orElseThrow()).payload().orElseThrow());
    }

    @Test
    void rejectsConflictingDuplicatesAndMetadataAndReleasesState() {
        assembler.accept(fragment(1, 0, 2, "a"), sender);
        assertThrows(IllegalArgumentException.class, () ->
            assembler.accept(fragment(1, 0, 2, "b"), sender));
        assembler.accept(fragment(1, 0, 2, "a"), sender);
        assertThrows(IllegalArgumentException.class, () ->
            assembler.accept(fragment(1, 1, 3, "b"), sender));
        assembler.accept(fragment(1, 0, 2, "a"), sender);
        PacketParser.Fragment<String> wrongReply = new PacketParser.Fragment<>(
            packetWithMetadata(new MessageId(DESTINATION, 1, 0, 1, 2),
                DESTINATION, new Address("::1", 12), null, null), new byte[] {'b'}, true);
        assertThrows(IllegalArgumentException.class, () -> assembler.accept(wrongReply, sender));
        assertTrue(assembler.accept(fragment(1, 0, 2, "a"), sender).isEmpty());
        assertTrue(assembler.accept(fragment(1, 1, 2, "b"), sender).isPresent());
    }

    @Test
    void expiryUsesFirstArrivalAndFreesAllExpiredMessages() {
        assembler.accept(fragment(1, 0, 2, "a"), sender);
        clock.set(PacketAssembler.EXPIRY_NANOS - 1);
        assertTrue(assembler.accept(fragment(1, 0, 2, "a"), sender).isEmpty());
        assembler.expire();
        clock.incrementAndGet();
        assertThrows(IllegalStateException.class, assembler::expire);
        assembler.expire();
        assertTrue(assembler.accept(fragment(1, 1, 2, "b"), sender).isEmpty());
    }

    @Test
    void enforcesPendingMessageLimitAndAllowsCompletionAtCapacity() {
        for (int id = 0; id < PacketAssembler.MAX_PENDING; id++) {
            assembler.accept(fragment(id, 0, 2, "x"), sender);
        }
        assertThrows(IllegalStateException.class, () ->
            assembler.accept(fragment(PacketAssembler.MAX_PENDING, 0, 2, "x"), sender));
        assertTrue(assembler.accept(fragment(0, 1, 2, "x"), sender).isPresent());
        assertTrue(assembler.accept(fragment(PacketAssembler.MAX_PENDING, 0, 2, "x"), sender).isEmpty());
    }

    @Test
    void enforcesExactAggregateByteLimitAndReleasesRejectedMessage() {
        byte[] block = new byte[PacketAssembler.MAX_BYTES / 2];
        assembler.accept(fragment(1, 0, 0, 3, block), sender);
        assembler.accept(fragment(2, 0, 0, 3, block), sender);
        assertThrows(IllegalStateException.class, () ->
            assembler.accept(fragment(1, 1, 3, "x"), sender));
        assertTrue(assembler.accept(fragment(3, 0, 2, "x"), sender).isEmpty());
        assembler.clear();
        byte[] half = new byte[PacketAssembler.MAX_BYTES / 2];
        assembler.accept(fragment(4, 0, 0, 2, half), sender);
        assertEquals(PacketAssembler.MAX_BYTES, assembler.accept(
            fragment(4, 0, 1, 2, half), sender).orElseThrow().bytes().length);
    }

    @Test
    void rejectsExcessiveCountsEmptyPartsAndInvalidCompletedUtf8() {
        assertThrows(IllegalArgumentException.class, () -> assembler.accept(
            fragment(1, 0, PacketAssembler.MAX_PARTS + 1, "x"), sender));
        assertThrows(IllegalArgumentException.class, () ->
            assembler.accept(fragment(1, 0, 2, ""), sender));
        assembler.accept(fragment(1, 0, 0, 2, new byte[] {(byte) 0xff}), sender);
        PacketParser.Fragment<String> result = assembler.accept(fragment(1, 1, 2, "x"), sender).orElseThrow();
        assertThrows(IllegalArgumentException.class, () -> parser.parsePayload(result));
        assertTrue(assembler.accept(fragment(1, 0, 2, "a"), sender).isEmpty());
    }
}
