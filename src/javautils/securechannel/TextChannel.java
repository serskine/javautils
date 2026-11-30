package javautils.securechannel;

import java.io.Closeable;
import java.io.IOException;

/**
 * A bidirectional, untrusted transport that carries single-line text messages.
 * <p>
 * Implementations need not provide any confidentiality or integrity: {@link SecureSession}
 * assumes everything sent here may be read, modified, dropped, replayed or reordered by an attacker.
 */
public interface TextChannel extends Closeable {

    /** Sends one text message (never contains line breaks when produced by {@link SecureSession}). */
    void send(String message) throws IOException;

    /**
     * Blocks until a message arrives.
     *
     * @return the next message, or {@code null} if the channel reached end-of-stream
     */
    String receive() throws IOException;
}
