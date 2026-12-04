package javautils.binary.compression;

public interface Archiver {
    byte[] compress(byte[] uncompressed);
    byte[] uncompress(byte[] compressed);
}
