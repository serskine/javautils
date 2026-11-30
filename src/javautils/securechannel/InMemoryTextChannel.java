package javautils.securechannel;

import java.io.IOException;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * In-memory {@link TextChannel} pair, useful for tests and demos. Messages sent on one end are
 * received on the other end.
 */
public final class InMemoryTextChannel implements TextChannel {

    private static final Object EOF = new Object();

    private final BlockingQueue<Object> inbox;
    private final BlockingQueue<Object> outbox;
    private volatile boolean closed;

    private InMemoryTextChannel(BlockingQueue<Object> inbox, BlockingQueue<Object> outbox) {
        this.inbox = inbox;
        this.outbox = outbox;
    }

    /** Creates two connected channel ends. */
    public static InMemoryTextChannel[] createPair() {
        BlockingQueue<Object> aToB = new LinkedBlockingQueue<>();
        BlockingQueue<Object> bToA = new LinkedBlockingQueue<>();
        return new InMemoryTextChannel[]{new InMemoryTextChannel(bToA, aToB), new InMemoryTextChannel(aToB, bToA)};
    }

    @Override
    public void send(String message) throws IOException {
        if (closed) {
            throw new IOException("Channel closed");
        }
        outbox.add(message);
    }

    @Override
    public String receive() throws IOException {
        try {
            Object o = inbox.take();
            if (o == EOF) {
                inbox.add(EOF);
                return null;
            }
            return (String) o;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while receiving", e);
        }
    }

    @Override
    public void close() {
        if (!closed) {
            closed = true;
            outbox.add(EOF);
        }
    }
}
