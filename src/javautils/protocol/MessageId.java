package javautils.protocol;

public class MessageId {
    private Address source;
    private int id;
    private int attempt;
    private int part, numParts;

    public MessageId(final Address source, final int id, final int attempt) {
        this(source, id, attempt, 0, 1);
    }

    public MessageId(final Address source, final int id, final int attempt, final int part, final int numParts) {
        if (numParts < 1 || part < 0 || part >= numParts) {
            throw new IllegalArgumentException("Message parts require 0 <= part < numParts and numParts >= 1");
        }
        this.source = source;
        this.id = id;
        this.attempt = attempt;
        this.part = part;
        this.numParts = numParts;
    }

    Address source() {
        return this.source;
    }

    int id() {
        return id;
    }

    int attempt() {
        return attempt;
    }

    int part() {
        return part;
    }

    int numParts() {
        return numParts;
    }
}
