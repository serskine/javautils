package javautils.securechannel;

import javautils.Logger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;

public class SecureCommunicationTest {

    private static final List<String> INBOX_A = new ArrayList<>();
    private static final List<String> INBOX_B = new ArrayList<>();

    private static final TextChannel CHANNEL_A_TO_B = new TextChannel() {
        @Override
        public void send(String message) throws IOException {
            messagesAtoB.addLast(message);
        }

        @Override
        public String receive() throws IOException {
            if (messagesBtoA.isEmpty()) {
                throw new IOException("messagesAtoB is empty!");
            }
            return messagesBtoA.removeFirst();
        }

        @Override
        public void close() throws IOException {

        }
    };
    private static final TextChannel CHANNEL_B_TO_A = new TextChannel() {
        @Override
        public void send(String message) throws IOException {
            messagesBtoA.addLast(message);
        }

        @Override
        public String receive() throws IOException {
            if (messagesAtoB.isEmpty()) {
                throw new IOException("messagesAtoB is empty!");
            }
            return messagesAtoB.getFirst();
        }

        @Override
        public void close() throws IOException {

        }
    };

    private static final byte[] HANDSHAKE_HASH = "HANDSHAKE_HASH".getBytes(StandardCharsets.UTF_8);

    private static final List<String> messagesAtoB = new LinkedList<>();
    private static final List<String> messagesBtoA = new LinkedList<>();

    @BeforeEach
    public void onSetup() {
        messagesAtoB.clear();
        messagesBtoA.clear();
    }

    @Test
    public void testCommunication() throws IOException {
        final byte[] keyA = createKey("keyA_1234567890_1234567890");
        final byte[] keyB = createKey("keyB_1234567890_1234567890");

        final CipherState cipherAtoB = new CipherState();
        cipherAtoB.initializeKey(keyA);

        final CipherState cipherBtoA = new CipherState();
        cipherBtoA.initializeKey(keyB);

        final SecureSession sessionAtoB = new SecureSession(
            CHANNEL_A_TO_B,
            cipherAtoB,
            cipherBtoA,
            HANDSHAKE_HASH
        );
        final SecureSession sessionBtoA = new SecureSession(
            CHANNEL_B_TO_A,
            cipherBtoA,
            cipherAtoB,
            HANDSHAKE_HASH
        );

        sessionAtoB.sendText("Hello World");

        Logger.info(sessionBtoA.receiveText());
    }

    private static byte[] createKey(String key) {
        byte[] a = new byte[32];
        byte[] str = key.getBytes(StandardCharsets.UTF_8);
        for(int i=0; i<a.length; i++) {
            a[i] = str[i % str.length];
        }
        return a;
    }
}
