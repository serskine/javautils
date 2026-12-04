package javautils.binary;

import javautils.Logger;

import java.util.function.Function;

public class Binary {

    public static final byte BYTE_MASK = (byte) 0xFF;
    public static final short SHORT_MASK = (short) 0xFFFF;
    public static final int INT_MASK = 0xFFFFFFFF;
    public static final long LONG_MASK = 0xFFFFFFFFFFFFFFFFL;
    public static final int FLOAT_MASK = INT_MASK;
    public static final long DOUBLE_MASK = LONG_MASK;
    public static final byte BOOLEAN_MASK = BYTE_MASK;


    public static final int SIZE_OF_BYTE = 1;
    public static final int SIZE_OF_SHORT = 2;
    public static final int SIZE_OF_INT = 4;
    public static final int SIZE_OF_LONG = 8;
    public static final int SIZE_OF_FLOAT = 4;
    public static final int SIZE_OF_DOUBLE = 8;
    public static final int SIZE_OF_CHAR = 2;
    public static final int SIZE_OF_BOOLEAN = 1;

    public static final int BITS_PER_BYTE = 8;
    public static final int BITS_PER_SHORT = BITS_PER_BYTE * SIZE_OF_SHORT;
    public static final int BITS_PER_INT = BITS_PER_BYTE * SIZE_OF_INT;
    public static final int BITS_PER_LONG = BITS_PER_BYTE * SIZE_OF_LONG;
    public static final int BITS_PER_FLOAT = BITS_PER_BYTE * SIZE_OF_FLOAT;
    public static final int BITS_PER_DOUBLE = BITS_PER_BYTE * SIZE_OF_DOUBLE;
    public static final int BITS_PER_BOOLEAN = BITS_PER_BYTE * SIZE_OF_BOOLEAN;
    public static final int BITS_PER_CHAR = BITS_PER_BYTE * SIZE_OF_CHAR;

    public static byte readByte(byte[] a, int offset) {
        return a[offset];
    }
    public static short readShort(byte[] a, int offset) {
        return (short) (((a[offset] & 0xFF) << BITS_PER_BYTE) | (a[offset + 1] & 0xFF));
    }

    public static int readInt(byte[] a, int offset) {
        return (readShort(a, offset) << BITS_PER_SHORT) | (readShort(a, offset + SIZE_OF_SHORT) & 0xFFFF);
    }

    public static long readLong(byte[] a, int offset) {
        int left = readInt(a, offset);
        int right = readInt(a, offset + SIZE_OF_INT);
        return ((long) left << BITS_PER_INT) | (right & 0xFFFFFFFFL);
    }

    public static char readChar(byte[] a, int offset) {
        return (char) readShort(a, offset);
    }

    public static float readFloat(byte[] a, int offset) {
        return Float.intBitsToFloat(readInt(a, offset));
    }

    public static double readDouble(byte[] a, int offset) {
        return Double.longBitsToDouble(readLong(a, offset));
    }

    public static boolean readBoolean(byte[] a, int offset) {
        return (a[offset] != 0);
    }

    public static int writeByte(byte[] a, int offset, byte v) {
        a[offset] = v;
        return SIZE_OF_BYTE;
    }

    public static int writeShort(byte[] a, int offset, short v) {
        a[offset] = left(v);
        a[offset+1] = right(v);

        return SIZE_OF_SHORT;
    }

    public static int writeChar(byte[] a, int offset, char v) {
        return writeShort(a, offset, (short) v);
    }

    public static int writeInt(byte[] a, int offset, int v) {
        offset += writeShort(a, offset, (short) ((v >>> BITS_PER_SHORT) & SHORT_MASK));
        writeShort(a, offset, (short) (v & SHORT_MASK));
        return SIZE_OF_INT;
    }

    public static int writeLong(byte[] a, int offset, long v) {
        offset += writeInt(a, offset, (int) ((v >>> BITS_PER_INT) & INT_MASK));
        writeInt(a, offset, (int) v);
        return SIZE_OF_LONG;
    }

    public static int writeFloat(byte[] a, int offset, float v) {
        return writeInt(a, offset, Float.floatToIntBits(v));
    }

    public static int writeDouble(byte[] a, int offset, double v) {
        return writeLong(a, offset, Double.doubleToLongBits(v));
    }

    public static int writeBoolean(byte[] a, int offset, boolean v) {
        return writeByte(a, offset, (byte) ((v) ? 0xFF : 0x00));
    }


    public byte[] toBytes(short... a) {
        byte[] b = new byte[a.length * SIZE_OF_SHORT];
        for(int i=0; i<a.length; i++) {
            writeShort(b, i*SIZE_OF_SHORT, a[i]);
        }
        return b;
    }

    public byte[] toBytes(char... a) {
        byte[] b = new byte[a.length * SIZE_OF_CHAR];
        for(int i=0; i<a.length; i++) {
            writeChar(b, i*SIZE_OF_CHAR, a[i]);
        }
        return b;
    }

    public byte[] toBytes(int... a) {
        byte[] b = new byte[a.length * SIZE_OF_INT];
        for(int i=0; i<a.length; i++) {
            writeInt(b, i*SIZE_OF_INT, a[i]);
        }
        return b;
    }

    public byte[] toBytes(long... a) {
        byte[] b = new byte[a.length * SIZE_OF_LONG];
        for(int i=0; i<a.length; i++) {
            writeLong(b, i*SIZE_OF_LONG, a[i]);
        }
        return b;
    }

    public static byte[] toBytes(float... a) {
        byte[] b = new byte[a.length * SIZE_OF_FLOAT];
        for(int i=0; i<a.length; i++) {
            writeFloat(b, i*SIZE_OF_FLOAT, a[i]);
        }
        return b;
    }

    public static byte[] toBytes(double... a) {
        byte[] b = new byte[a.length * SIZE_OF_DOUBLE];
        for(int i=0; i<a.length; i++) {
            writeDouble(b, i*SIZE_OF_DOUBLE, a[i]);
        }
        return b;
    }

    public static byte[] toBytes(boolean... a) {
        byte[] b = new byte[a.length * SIZE_OF_BOOLEAN];
        for(int i=0; i<a.length; i++) {
            writeBoolean(b, i*SIZE_OF_BOOLEAN, a[i]);
        }
        return b;
    }

    public static int copyByteArray(int numBytes, byte[] source, int sourceOffset, byte[] target, int targetOffset) {
        if (source==target) {
            if (targetOffset < sourceOffset) {
                for(int i=0; i<numBytes; i++) {
                    target[targetOffset + i] = source[sourceOffset + i];
                }
            }
            if (targetOffset > sourceOffset) {
                for(int i=numBytes-1; i>=0; i--) {
                    target[targetOffset + i] = source[sourceOffset + i];
                }
            }
        } else {
            for(int i=0; i<numBytes; i++) {
                target[targetOffset + i] = source[sourceOffset + i];
            }
        }
        return numBytes;
    }

    public static int writeByteArray(byte[] target, int targetOffset, byte[] source) {
        return copyByteArray(source.length, source, 0, target, targetOffset);
    }

    public static <T> int writeArray(byte[] b, int targetOffset, Function<T, byte[]> serializer, T... items) {
        int bytesWritten = 0;
        for(int i=0; i<items.length; i++) {
            byte[] asBytes = serializer.apply(items[i]);
            bytesWritten += copyByteArray(asBytes.length, asBytes, 0, b, targetOffset + bytesWritten);
        }
        return bytesWritten;
    }

    public static int writeShortArray(byte[] target, int offset, short...items) {
        int bytesWritten = 0;
        for(int i=0; i<items.length; i++) {
            offset += writeShort(target, offset + bytesWritten, items[i]);
        }
        return bytesWritten;
    }

    public static int writeIntArray(byte[] target, int offset, int...items) {
        int bytesWritten = 0;
        for(int i=0; i<items.length; i++) {
            offset += writeInt(target, offset + bytesWritten, items[i]);
        }
        return bytesWritten;
    }

    public static int writeLongArray(byte[] target, int offset, long...items) {
        int bytesWritten = 0;
        for(int i=0; i<items.length; i++) {
            offset += writeLong(target, offset + bytesWritten, items[i]);
        }
        return bytesWritten;
    }

    public static int writeFloatArray(byte[] target, int offset, float...items) {
        int bytesWritten = 0;
        for(int i=0; i<items.length; i++) {
            offset += writeFloat(target, offset + bytesWritten, items[i]);
        }
        return bytesWritten;
    }

    public static int writeDoubleArray(byte[] target, int offset, double...items) {
        int bytesWritten = 0;
        for(int i=0; i<items.length; i++) {
            offset += writeDouble(target, offset + bytesWritten, items[i]);
        }
        return bytesWritten;
    }

    public static int writeBooleanArray(byte[] target, int offset, boolean...items) {
        int bytesWritten = 0;
        for(int i=0; i<items.length; i++) {
            offset += writeBoolean(target, offset + bytesWritten, items[i]);
        }
        return bytesWritten;
    }

    public static int writeHeaderAndPayload(byte[] target, int offset, byte[] header, byte[] payload) {
        int bytesWritten = writeByteArray(target, offset, header);
        bytesWritten += writeByteArray(target, offset + bytesWritten, payload);
        return bytesWritten;
    }

    public static int sizeOfBlock(byte[] a) {
        return SIZE_OF_INT + a.length;
    }

    public static byte[] readBlock(byte[] a, int offset) {
        int size = readInt(a, offset);
        final byte[] b = new byte[size];
        int bytesRead = SIZE_OF_INT + copyByteArray(size, a, offset, b, 0);
        return b;
    }

    public static int writeBlock(byte[] target, int offset, byte[] source) {
        writeInt(target, offset, source.length);
        writeByteArray(target, offset + SIZE_OF_INT, source);
        return sizeOfBlock(source);
    }

    public static boolean getBitFromLeft(byte v, int bit) {
        return ((v & 0xC0) >>> bit) != 0;
    }

    public static boolean getBitFromLeft(short v, int bit) {
        return ((v & 0xC000) >>> bit) != 0;
    }

    public static boolean getBitFromLeft(char v, int bit) {
        return ((v & 0xC000) >>> bit) != 0;
    }

    public static boolean getBitFromLeft(int v, int bit) {
        return ((v & 0xC0000000) >>> bit) != 0;
    }

    public static boolean getBitFromLeft(long v, int bit) {
        return ((v & 0xC000000000000000L) >>> bit) != 0;
    }

    public static boolean getBitFromLeft(float v, int bit) {
        return getBitFromLeft(Float.floatToIntBits(v), bit);
    }

    public static boolean getBitFromLeft(double v, int bit) {
        return getBitFromLeft(Double.doubleToLongBits(v), bit);
    }
    

    public static boolean getBitFromRight(byte v, int bit) {
        return ((v & 0x01) << bit) != 0;
    }

    public static boolean getBitFromRight(short v, int bit) {
        return ((v & 0x0001) << bit) != 0;
    }

    public static boolean getBitFromRight(char v, int bit) {
        return ((v & 0x0001)) != 0;
    }

    public static boolean getBitFromRight(int v, int bit) {
        return ((v & 0x00000001) << bit) != 0;
    }

    public static boolean getBitFromRight(long v, int bit) {
        return ((v & 0x0000000000000001) << bit) != 0;
    }

    public static boolean getBitFromRight(float v, int bit) {
        return getBitFromRight(Float.floatToIntBits(v), bit);
    }

    public static boolean getBitFromRight(double v, int bit) {
        return getBitFromRight(Double.doubleToLongBits(v), bit);
    }

    public static char leftHex(byte v) {
        final byte x = (byte) ((v & 0xF0) >>> BITS_PER_BYTE/2);
        return rightHex(x);
    }

    public static char rightHex(byte x) {
        byte v = (byte) (x & 0x0F);
        switch(v) {
            case 0:  return '0';
            case 1:  return '1';
            case 2:  return '2';
            case 3:  return '3';
            case 4:  return '4';
            case 5:  return '5';
            case 6:  return '6';
            case 7:  return '7';
            case 8:  return '8';
            case 9:  return '9';
            case 10:  return 'A';
            case 11:  return 'B';
            case 12:  return 'C';
            case 13:  return 'D';
            case 14:  return 'E';
            case 15:  return 'F';
            default:
                throw new IllegalArgumentException(toBinary(x));
        }
    }


    public static final String toHex(byte v) {
        return "" + leftHex(v) + rightHex(v);
    }

    public static final String toHex(short v) {
        return toHex(left(v)) + toHex(right(v));
    }

    public static final String toHex(int v) {
        return toHex(left(v)) + toHex(right(v));
    }

    public static final String toHex(long v) {
        return toHex(left(v)) + toHex(right(v));
    }


    public static final String toHex(float v) {
        return toHex(left(v)) + toHex(right(v));
    }


    public static final String toHex(double v) {
        return toHex(left(v)) + toHex(right(v));
    }



    public static final String toBinary(byte v) {
        final StringBuilder sb = new StringBuilder();
        for(int i=0; i<BITS_PER_BYTE; i++) {
            sb.append(getBitFromLeft(v, i) ? '1' : '0');
        }
        return sb.toString();
    }


    public static final String toBinary(short v) {
        final StringBuilder sb = new StringBuilder();
        for(int i=0; i<BITS_PER_SHORT; i++) {
            sb.append(getBitFromLeft(v, i) ? 1 : 0);
        }
        return sb.toString();
    }

    public static final String toBinary(char v) {
    final StringBuilder sb = new StringBuilder();
        for(int i=0; i<BITS_PER_CHAR; i++) {
            sb.append(getBitFromLeft(v, i) ? 1 : 0);
        }
        return sb.toString();
    }

    public static final String toBinary(int v) {
        final StringBuilder sb = new StringBuilder();
        for(int i=0; i<BITS_PER_INT; i++) {
            sb.append(getBitFromLeft(v, i) ? 1 : 0);
        }
        return sb.toString();
    }

    public static final String toHex(boolean v) {
        return (v) ? "FF" : "00";
    }

    public static final String toBinary(long v) {
        final StringBuilder sb = new StringBuilder();
        for(int i=0; i<BITS_PER_LONG; i++) {
            sb.append(getBitFromLeft(v, i) ? 1 : 0);
        }
        return sb.toString();
    }

    public static final String toBinary(float v) {
        final StringBuilder sb = new StringBuilder();
        for(int i=0; i<BITS_PER_FLOAT; i++) {
            sb.append(getBitFromLeft(v, i) ? 1 : 0);
        }
        return sb.toString();
    }

    public static final String toBinary(double v) {
        final StringBuilder sb = new StringBuilder();
        for(int i=0; i<BITS_PER_DOUBLE; i++) {
            sb.append(getBitFromLeft(v, i) ? 1 : 0);
        }
        return sb.toString();
    }

    public static byte left(short v) {  return (byte) ((v & 0xFF00) >> 8);    }
    public static byte left(char v) {  return (byte) ((v & 0xFF00) >> 8);    }
    public static short left(int v) {  return (short) ((v & 0xFFFF0000) >> 16);    }
    public static int left(long v) {  return (int) ((v & 0xFFFFFFFF00000000L) >> 32);    }

    public static short left(float v) { return left(Float.floatToIntBits(v));   }
    public static int left(double v) { return left(Double.doubleToLongBits(v)); }

    public static byte right(short v) { return (byte) (v & 0x00FF); }

    public static byte right(char v) { return (byte) (v & 0x00FF); }

    public static short right(int v) { return (short) (v & 0x0000FFFF); }
    public static int right(long v) { return (int) (v & 0x00000000FFFFFFFFL); }

    public static short right(float v) { return right(Float.floatToIntBits(v)); }

    public static int right(double v) { return right(Double.doubleToLongBits(v)); }

    public static int compare(byte[] a, byte[] b) {
        if (a.length != b.length) {
            throw new IllegalArgumentException(String.format("byte arrays are not the same length. (%s != %s)", a.length, b.length));
        }
        return compare(a, 0, b, 0, Math.max(a.length, b.length));
    }
    /**
     *
     * @param a is the left array
     * @param idxA is where we start comparing
     * @param b is the right array
     * @param idxB is where we start comparing
     * @param numCmp is the number of bytes we compare
     * @return 0 if all bytes the same
     *         -(i+1) where a[i] < b[i]
     *         (i+1) where a[i] > b[i]
     */
    public static int compare(byte[] a, int idxA, byte[] b, int idxB, int numCmp) {
        int cmp = 0;

        for(int i=0; i<numCmp && cmp==0; i++) {
            cmp = (a[i]<0) ? -(i+1) : (a[i]>0) ? (i+1) : 0;
        }
        return cmp;
    }

}
