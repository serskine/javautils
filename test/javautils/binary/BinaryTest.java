package javautils.binary;

import javautils.Logger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static javautils.binary.Binary.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

public class BinaryTest {

    public static final int BUFFER_SIZE = 1024;
    byte[] buffer;

    @BeforeEach
    public void onSetup() {
        buffer = new byte[BUFFER_SIZE];
    }


    @Test
    public void readWriteByte() {

        final byte expected = 0x3F;

        Logger.info(String.format("Expected = %s", Binary.toHex(expected)));

        Binary.writeByte(buffer, 0, expected);
        Binary.writeByte(buffer, SIZE_OF_BYTE, expected);

        final byte observed1 = Binary.readByte(buffer, 0);
        final byte observed2 = Binary.readByte(buffer, SIZE_OF_BYTE);

        assertEquals(Binary.toHex(expected), Binary.toHex(observed1));
        assertEquals(Binary.toHex(expected), Binary.toHex(observed2));
    }


    @Test
    public void readWriteShort() {

        final short expected = (short) 0x3FA5;

        Logger.info(String.format("Expected = %s", Binary.toHex(expected)));

        Binary.writeShort(buffer, 0, expected);
        Binary.writeShort(buffer, SIZE_OF_SHORT, expected);

        final short observed1 = Binary.readShort(buffer, 0);
        final short observed2 = Binary.readShort(buffer, SIZE_OF_SHORT);

        assertEquals(Binary.toHex(expected), Binary.toHex(observed1));
        assertEquals(Binary.toHex(expected), Binary.toHex(observed2));
    }

    @Test
    public void readShortUsesBigEndianBytesAtOffset() {
        byte[] bytes = {0, 0x12, (byte) 0xFF, (byte) 0x80, 0, (byte) 0xFF, (byte) 0xFF};
        assertEquals((short) 0x12FF, Binary.readShort(bytes, 1));
        assertEquals(Short.MIN_VALUE, Binary.readShort(bytes, 3));
        assertEquals((short) -1, Binary.readShort(bytes, 5));
    }

    @Test
    public void readWriteChar() {

        final char expected = 'a';

        Logger.info(String.format("Expected = %s", Binary.toHex(expected)));

        Binary.writeChar(buffer, 0, expected);
        Binary.writeChar(buffer, SIZE_OF_CHAR, expected);

        final char observed1 = Binary.readChar(buffer, 0);
        final char observed2 = Binary.readChar(buffer, SIZE_OF_CHAR);

        assertEquals(Binary.toHex(expected), Binary.toHex(observed1));
        assertEquals(Binary.toHex(expected), Binary.toHex(observed2));
    }


    @Test
    public void readWriteInt() {

        final int expected = 0x057321AF;

        Logger.info(String.format("Expected = %s", Binary.toHex(expected)));

        Binary.writeInt(buffer, 0, expected);
        Binary.writeInt(buffer, SIZE_OF_INT, expected);

        final int observed1 = Binary.readInt(buffer, 0);
        final int observed2 = Binary.readInt(buffer, SIZE_OF_INT);

        assertEquals(Binary.toHex(expected), Binary.toHex(observed1));
        assertEquals(Binary.toHex(expected), Binary.toHex(observed2));
    }


    @Test
    public void readLongUsesBigEndianBytesAtOffset() {
        byte[] bytes = {0, 0x12, 0x34, (byte) 0x80, 0x01,
            (byte) 0x89, (byte) 0xAB, (byte) 0xCD, (byte) 0xEF, 0};
        assertEquals(0x1234800189ABCDEFL, Binary.readLong(bytes, 1));
        assertEquals(Long.MIN_VALUE, Binary.readLong(
            new byte[]{(byte) 0x80, 0, 0, 0, 0, 0, 0, 0}, 0));
        assertEquals(-1L, Binary.readLong(
            new byte[]{-1, -1, -1, -1, -1, -1, -1, -1}, 0));
    }

    @Test
    public void readWriteLong() {

        final long expected = 0x0123456789ABCDEFL;

        Logger.info(String.format("Expected = %s", Binary.toHex(expected)));

        Binary.writeLong(buffer, 0, expected);
        Binary.writeLong(buffer, SIZE_OF_LONG, expected);

        final long observed1 = Binary.readLong(buffer, 0);
        final long observed2 = Binary.readLong(buffer, SIZE_OF_LONG);

        assertEquals(expected, observed1);
        assertEquals(expected, observed2);
    }


    @Test
    public void readWriteFloat() {

        final float expected = 3.141562597F;

        Logger.info(String.format("Expected = %s", Binary.toHex(expected)));

        Binary.writeFloat(buffer, 0, expected);
        Binary.writeFloat(buffer, SIZE_OF_INT, expected);

        final float observed1 = Binary.readFloat(buffer, 0);
        final float observed2 = Binary.readFloat(buffer, SIZE_OF_FLOAT);

        assertEquals(Binary.toHex(expected), Binary.toHex(observed1));
        assertEquals(Binary.toHex(expected), Binary.toHex(observed2));
    }


    @Test
    public void readWriteDouble() {

        final double expected = Math.PI;

        Logger.info(String.format("Expected = %s", Binary.toHex(expected)));

        Binary.writeDouble(buffer, 0, expected);
        Binary.writeDouble(buffer, SIZE_OF_DOUBLE, expected);

        final double observed1 = Binary.readDouble(buffer, 0);
        final double observed2 = Binary.readDouble(buffer, SIZE_OF_DOUBLE);

        assertEquals(Binary.toHex(expected), Binary.toHex(observed1));
        assertEquals(Binary.toHex(expected), Binary.toHex(observed2));
    }
    @Test
    public void readWriteBoolean() {

        final boolean expected = true;

        Logger.info(String.format("Expected = %s", Binary.toHex(expected)));

        Binary.writeBoolean(buffer, 0, expected);
        Binary.writeBoolean(buffer, SIZE_OF_BOOLEAN, expected);

        final boolean observed1 = Binary.readBoolean(buffer, 0);
        final boolean observed2 = Binary.readBoolean(buffer, SIZE_OF_BOOLEAN);

        assertEquals(Binary.toHex(expected), Binary.toHex(observed1));
        assertEquals(Binary.toHex(expected), Binary.toHex(observed2));
    }



}
