package javautils.protocol;

public class Address {

    private final String ip;
    private final int port;

    public Address(final String ip, final int port) {
        this.ip = ip;
        this.port = port;
    }

    String ip() {
        return this.ip;
    }

    int port() {
        return this.port;
    }
}
