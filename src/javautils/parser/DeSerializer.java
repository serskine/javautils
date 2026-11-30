package javautils.parser;

public interface DeSerializer<T> {
    T fromBytes(byte[] item);
}
