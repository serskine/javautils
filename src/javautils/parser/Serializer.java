package javautils.parser;

import java.util.function.Function;

public interface Serializer<T> {
    default byte[] toBytes(T item) {
        final int numBytes = sizeOf(item);
        final byte[] a = new byte[numBytes];
        writeBytes(item, a, 0);
        return a;
    }

    int sizeOf(T item);
    void writeBytes(T item, byte[] a, int offset);

}
