package javautils.binary;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class BinaryTest {

    @Test
    public void constantsDescribePrimitiveSizesAndMasks() {
        assertEquals((byte) 0xFF, Binary.BYTE_MASK);
        assertEquals((short) 0xFFFF, Binary.SHORT_MASK);
        assertEquals(0xFFFFFFFF, Binary.INT_MASK);
        assertEquals(0xFFFFFFFFFFFFFFFFL, Binary.LONG_MASK);
        assertEquals(Binary.INT_MASK, Binary.FLOAT_MASK);
        assertEquals(Binary.LONG_MASK, Binary.DOUBLE_MASK);
        assertEquals(Binary.BYTE_MASK, Binary.BOOLEAN_MASK);

        assertEquals(1, Binary.SIZE_OF_BYTE);
        assertEquals(2, Binary.SIZE_OF_SHORT);
        assertEquals(4, Binary.SIZE_OF_INT);
        assertEquals(8, Binary.SIZE_OF_LONG);
        assertEquals(4, Binary.SIZE_OF_FLOAT);
        assertEquals(8, Binary.SIZE_OF_DOUBLE);
        assertEquals(1, Binary.SIZE_OF_BOOLEAN);
        assertEquals(2, Binary.SIZE_OF_CHAR);

        assertEquals(8, Binary.BITS_PER_BYTE);
        assertEquals(16, Binary.BITS_PER_SHORT);
        assertEquals(32, Binary.BITS_PER_INT);
        assertEquals(64, Binary.BITS_PER_LONG);
        assertEquals(32, Binary.BITS_PER_FLOAT);
        assertEquals(64, Binary.BITS_PER_DOUBLE);
        assertEquals(8, Binary.BITS_PER_BOOLEAN);
        assertEquals(16, Binary.BITS_PER_CHAR);
    }

    @Test
    public void readByteUsesRequestedOffset() {
        assertEquals((byte) 0xFE, Binary.readByte(new byte[]{0x12, (byte) 0xFE, 0x34}, 1));
    }

    @Test
    public void readShortAndCharUseBigEndianUnsignedBytes() {
        assertEquals((short) 0x1234, Binary.readShort(new byte[]{0x12, 0x34}, 0));
    }

    @Test
    public void readCharUsesBigEndianUnsignedBytes() {
        assertEquals(0xABCD, Binary.readChar(new byte[]{(byte) 0xAB, (byte) 0xCD}, 0));
    }

    @Test
    public void readIntUsesBigEndianBytes() {
        assertEquals(0x89ABCDEF, Binary.readInt(new byte[]{(byte) 0x89, (byte) 0xAB, (byte) 0xCD, (byte) 0xEF}, 0));
    }

    @Test
    public void readLongUsesBigEndianBytes() {
        assertEquals(0x0123456789ABCDEFL, Binary.readLong(
                new byte[]{0x01, 0x23, 0x45, 0x67, (byte) 0x89, (byte) 0xAB, (byte) 0xCD, (byte) 0xEF}, 0));
    }

    @Test
    public void readFloatPreservesIeee754Value() {
        assertEquals(1.5f, Binary.readFloat(new byte[]{0x3F, (byte) 0xC0, 0, 0}, 0));
    }

    @Test
    public void readDoublePreservesIeee754Value() {
        assertEquals(-2.25d, Binary.readDouble(new byte[]{(byte) 0xC0, 0x02, 0, 0, 0, 0, 0, 0}, 0));
    }

    @Test
    public void readBooleanTreatsOnlyZeroAsFalse() {
        byte[] bytes = {0, 1, (byte) 0xFF};
        assertFalse(Binary.readBoolean(bytes, 0));
        assertTrue(Binary.readBoolean(bytes, 1));
        assertTrue(Binary.readBoolean(bytes, 2));
    }

    @Test
    public void writeByteShortAndCharUseBigEndianBytesAndReturnSizes() {
        byte[] bytes = new byte[5];
        assertEquals(1, Binary.writeByte(bytes, 0, (byte) 0xFE));
        assertEquals(2, Binary.writeShort(bytes, 1, (short) 0x1234));
        assertEquals(2, Binary.writeChar(bytes, 3, (char) 0xABCD));
        assertArrayEquals(new byte[]{(byte) 0xFE, 0x12, 0x34, (byte) 0xAB, (byte) 0xCD}, bytes);
    }

    @Test
    public void writeIntAndLongUseBigEndianBytesAndReturnSizes() {
        byte[] bytes = new byte[12];
        assertEquals(4, Binary.writeInt(bytes, 0, 0x89ABCDEF));
        assertEquals(8, Binary.writeLong(bytes, 4, 0x0123456789ABCDEFL));
        assertArrayEquals(new byte[]{
                (byte) 0x89, (byte) 0xAB, (byte) 0xCD, (byte) 0xEF,
                0x01, 0x23, 0x45, 0x67, (byte) 0x89, (byte) 0xAB, (byte) 0xCD, (byte) 0xEF
        }, bytes);
    }

    @Test
    public void writeFloatAndDoubleUseIeee754BigEndianBytes() {
        byte[] bytes = new byte[12];
        assertEquals(4, Binary.writeFloat(bytes, 0, 1.5f));
        assertEquals(8, Binary.writeDouble(bytes, 4, -2.25d));
        assertArrayEquals(new byte[]{
                0x3F, (byte) 0xC0, 0, 0,
                (byte) 0xC0, 0x02, 0, 0, 0, 0, 0, 0
        }, bytes);
    }

    @Test
    public void writeBooleanStoresZeroOrOneAndReturnsSize() {
        byte[] bytes = new byte[2];
        assertEquals(1, Binary.writeBoolean(bytes, 0, true));
        assertEquals(1, Binary.writeBoolean(bytes, 1, false));
        assertArrayEquals(new byte[]{1, 0}, bytes);
    }

    @Test
    public void toBytesSerializesShortsInBigEndianOrder() {
        assertArrayEquals(new byte[]{0x12, 0x34, (byte) 0xFF, (byte) 0xFE},
                new Binary().toBytes((short) 0x1234, (short) 0xFFFE));
    }

    @Test
    public void toBytesSerializesCharsInBigEndianOrder() {
        assertArrayEquals(new byte[]{0x12, 0x34, (byte) 0xAB, (byte) 0xCD},
                new Binary().toBytes((char) 0x1234, (char) 0xABCD));
    }

    @Test
    public void toBytesSerializesIntsInBigEndianOrder() {
        assertArrayEquals(new byte[]{0x01, 0x23, 0x45, 0x67, (byte) 0x89, (byte) 0xAB, (byte) 0xCD, (byte) 0xEF},
                new Binary().toBytes(0x01234567, 0x89ABCDEF));
    }

    @Test
    public void toBytesSerializesLongsInBigEndianOrder() {
        assertArrayEquals(new byte[]{0x01, 0x23, 0x45, 0x67, (byte) 0x89, (byte) 0xAB, (byte) 0xCD, (byte) 0xEF},
                new Binary().toBytes(0x0123456789ABCDEFL));
    }

    @Test
    public void toBytesSerializesFloatsInBigEndianOrder() {
        assertArrayEquals(new byte[]{0x3F, (byte) 0xC0, 0, 0}, Binary.toBytes(1.5f));
    }

    @Test
    public void toBytesSerializesDoublesInBigEndianOrder() {
        assertArrayEquals(new byte[]{(byte) 0xC0, 0x02, 0, 0, 0, 0, 0, 0}, Binary.toBytes(-2.25d));
    }

    @Test
    public void toBytesSerializesBooleansAsZeroOrOne() {
        assertArrayEquals(new byte[]{1, 0}, Binary.toBytes(true, false));
    }

    @Test
    public void copyByteArrayCopiesBetweenArraysAndHandlesOverlappingRanges() {
        byte[] source = {1, 2, 3, 4};
        byte[] target = {0, 0, 0, 0, 0, 0};
        assertEquals(3, Binary.copyByteArray(3, source, 1, target, 2));
        assertArrayEquals(new byte[]{0, 0, 2, 3, 4, 0}, target);

        byte[] leftOverlap = {1, 2, 3, 4, 5};
        assertEquals(4, Binary.copyByteArray(4, leftOverlap, 1, leftOverlap, 0));
        assertArrayEquals(new byte[]{2, 3, 4, 5, 5}, leftOverlap);

        byte[] rightOverlap = {1, 2, 3, 4, 5};
        assertEquals(4, Binary.copyByteArray(4, rightOverlap, 0, rightOverlap, 1));
        assertArrayEquals(new byte[]{1, 1, 2, 3, 4}, rightOverlap);
    }

    @Test
    public void writeByteArrayAndWriteArrayAppendAtRequestedOffset() {
        byte[] target = new byte[7];
        assertEquals(2, Binary.writeByteArray(target, 1, new byte[]{0x12, 0x34}));
        assertEquals(3, Binary.writeArray(target, 3, value -> new byte[]{(byte) (int) value}, 0x56, 0x78, 0x09));
        assertArrayEquals(new byte[]{0, 0x12, 0x34, 0x56, 0x78, 0x09, 0}, target);
    }

    @Test
    public void writeShortArrayWritesAllItemsAndReturnsBytesWritten() {
        byte[] target = new byte[6];
        int bytesWritten = Binary.writeShortArray(target, 1, (short) 0x1234, (short) 0x5678);
        assertArrayEquals(new byte[]{0, 0x12, 0x34, 0x56, 0x78, 0}, target);
        assertEquals(4, bytesWritten);
    }

    @Test
    public void writeIntArrayWritesAllItemsAndReturnsBytesWritten() {
        byte[] target = new byte[10];
        int bytesWritten = Binary.writeIntArray(target, 1, 0x12345678, 0x09ABCDEF);
        assertArrayEquals(new byte[]{0, 0x12, 0x34, 0x56, 0x78, 0x09, (byte) 0xAB, (byte) 0xCD, (byte) 0xEF, 0}, target);
        assertEquals(8, bytesWritten);
    }

    @Test
    public void writeLongArrayWritesAllItemsAndReturnsBytesWritten() {
        byte[] target = new byte[18];
        int bytesWritten = Binary.writeLongArray(target, 1, 0x0123456789ABCDEFL, 0xFEDCBA9876543210L);
        assertArrayEquals(new byte[]{
                0, 0x01, 0x23, 0x45, 0x67, (byte) 0x89, (byte) 0xAB, (byte) 0xCD, (byte) 0xEF,
                (byte) 0xFE, (byte) 0xDC, (byte) 0xBA, (byte) 0x98, 0x76, 0x54, 0x32, 0x10, 0
        }, target);
        assertEquals(16, bytesWritten);
    }

    @Test
    public void writeFloatArrayWritesAllItemsAndReturnsBytesWritten() {
        byte[] target = new byte[10];
        int bytesWritten = Binary.writeFloatArray(target, 1, 1.5f, -2.25f);
        assertArrayEquals(new byte[]{0, 0x3F, (byte) 0xC0, 0, 0, (byte) 0xC0, 0x10, 0, 0, 0}, target);
        assertEquals(8, bytesWritten);
    }

    @Test
    public void writeDoubleArrayWritesAllItemsAndReturnsBytesWritten() {
        byte[] target = new byte[18];
        int bytesWritten = Binary.writeDoubleArray(target, 1, 1.5d, -2.25d);
        assertArrayEquals(new byte[]{
                0, 0x3F, (byte) 0xF8, 0, 0, 0, 0, 0, 0,
                (byte) 0xC0, 0x02, 0, 0, 0, 0, 0, 0, 0
        }, target);
        assertEquals(16, bytesWritten);
    }

    @Test
    public void writeBooleanArrayWritesAllItemsAndReturnsBytesWritten() {
        byte[] target = new byte[4];
        assertEquals(3, Binary.writeBooleanArray(target, 1, true, false, true));
        assertArrayEquals(new byte[]{0, 1, 0, 1}, target);
    }

    @Test
    public void writeHeaderAndPayloadConcatenatesBothArrays() {
        byte[] target = new byte[7];
        assertEquals(5, Binary.writeHeaderAndPayload(target, 1, new byte[]{1, 2}, new byte[]{3, 4, 5}));
        assertArrayEquals(new byte[]{0, 1, 2, 3, 4, 5, 0}, target);
    }

    @Test
    public void blockSizeAndReadWriteBlockIncludeLengthPrefix() {
        byte[] payload = {0x12, 0x34, 0x56};
        assertEquals(7, Binary.sizeOfBlock(payload));

        byte[] encoded = new byte[9];
        assertEquals(7, Binary.writeBlock(encoded, 1, payload));
        assertArrayEquals(new byte[]{0, 0, 0, 0, 3, 0x12, 0x34, 0x56, 0}, encoded);
        assertArrayEquals(payload, Binary.readBlock(encoded, 1));
    }

    @Test
    public void getBitFromRightUsesZeroBasedLeastSignificantBitIndex() {
        assertAll(
                () -> assertTrue(Binary.getBitFromRight((byte) 0x80, 7)),
                () -> assertTrue(Binary.getBitFromRight((short) 0x8000, 15)),
                () -> assertTrue(Binary.getBitFromRight((char) 0x8000, 15)),
                () -> assertTrue(Binary.getBitFromRight(0x80000000, 31)),
                () -> assertTrue(Binary.getBitFromRight(0x8000000000000000L, 63)),
                () -> assertTrue(Binary.getBitFromRight(Float.intBitsToFloat(0x80000000), 31)),
                () -> assertTrue(Binary.getBitFromRight(Double.longBitsToDouble(0x8000000000000000L), 63)),
                () -> assertFalse(Binary.getBitFromRight((byte) 0x80, 0)),
                () -> assertFalse(Binary.getBitFromRight((char) 0x8000, 0))
        );
    }

    @Test
    public void getBitFromLeftUsesZeroBasedMostSignificantBitIndex() {
        assertAll(
                () -> assertTrue(Binary.getBitFromLeft((byte) 0x80, 0)),
                () -> assertTrue(Binary.getBitFromLeft((short) 0x8000, 0)),
                () -> assertTrue(Binary.getBitFromLeft((char) 0x0001, 15)),
                () -> assertTrue(Binary.getBitFromLeft(0x80000000, 0)),
                () -> assertTrue(Binary.getBitFromLeft(0x0000000000000001L, 63)),
                () -> assertTrue(Binary.getBitFromLeft(Float.intBitsToFloat(0x80000000), 0)),
                () -> assertTrue(Binary.getBitFromLeft(Double.longBitsToDouble(0x0000000000000001L), 63)),
                () -> assertFalse(Binary.getBitFromLeft((byte) 0x80, 7))
        );
    }

}
