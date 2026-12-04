package javautils.binary.compression;

import javautils.binary.Binary;

public class RunLengthEncoder implements Archiver {

    public int bytesCompressed(byte[] uncompressed) {

        int bytesRequired = 0;

        int readOffset = 0;
        bytesRequired += Binary.SIZE_OF_INT;

        while(readOffset < uncompressed.length) {
            boolean runInProgress = readOffset < uncompressed.length;
            byte runSize = 1;
            final byte standard = Binary.readByte(uncompressed, readOffset);
            while (runInProgress) {
                runSize++;
                runInProgress = (readOffset < uncompressed.length) && isSame(standard, uncompressed[readOffset + runSize]);
            }
            readOffset += runSize;
            bytesRequired += Binary.SIZE_OF_BYTE + Binary.SIZE_OF_BYTE;
        }
        return bytesRequired;
    }

    @Override
    public byte[] compress(byte[] uncompressed) {

        final byte[] a = new byte[bytesCompressed(uncompressed)];
        int readOffset = 0;
        int writeOffset = 0;
        writeOffset += Binary.writeInt(a, writeOffset, uncompressed.length);

        while(readOffset < uncompressed.length) {
            boolean runInProgress = readOffset < uncompressed.length;
            byte runSize = 1;
            final byte standard = Binary.readByte(uncompressed, readOffset);
            readOffset += Binary.SIZE_OF_BYTE;
            while (runInProgress) {
                runSize++;
                runInProgress = (readOffset < uncompressed.length) && isSame(standard, uncompressed[readOffset + runSize]);
            }
            readOffset += runSize * Binary.SIZE_OF_BYTE;
            writeOffset += Binary.writeByte(a, writeOffset, runSize);
            writeOffset += Binary.writeByte(a, writeOffset, standard);
        }

        final byte[] truncated = new byte[writeOffset];
        Binary.copyByteArray(writeOffset, a, 0, truncated, 0);

        return truncated;
    }

    @Override
    public byte[] uncompress(byte[] compressed) {
        byte[] a = new byte[Binary.readInt(compressed, 0)];
        int readOffset = Binary.SIZE_OF_INT;
        int writeOffset = 0;
        while(writeOffset < a.length) {
            final byte runSize = Binary.readByte(compressed, readOffset);
            readOffset += Binary.SIZE_OF_BYTE;
            final byte standard = Binary.readByte(compressed, readOffset);
            readOffset += Binary.SIZE_OF_BYTE;
            for(byte i=0; i<runSize && writeOffset < a.length; i++) {
                writeOffset += Binary.writeByte(a, writeOffset, standard);
            }
        }
        return a;

    }

    boolean isSame(byte a, byte b) {
        return a==b;
    }
}
