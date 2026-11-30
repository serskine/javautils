package javautils.securechannel;

import java.io.IOException;

/**
 * Thrown when a protocol violation, authentication failure, tampering, replay or reordering is
 * detected. After this exception the {@link SecureSession} is permanently unusable.
 */
public class ProtocolException extends IOException {

    public ProtocolException(String message) {
        super(message);
    }

    public ProtocolException(String message, Throwable cause) {
        super(message, cause);
    }
}
