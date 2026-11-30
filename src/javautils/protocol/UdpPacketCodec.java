package javautils.protocol;

import javautils.protocol.udp.UdpPacket;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Lossless binary UDP1 envelopes containing all UdpPacket fields.
 * Null values are distinct from empty payloads and empty address strings.
 */
public final class UdpPacketCodec {
    public static final int MAX_DATAGRAM_BYTES = 65_507;
    private static final int MAGIC = 0x55445031;

    private UdpPacketCodec() {}

    public static byte[] encode(UdpPacket packet) {
        Objects.requireNonNull(packet, "packet");
        try {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            DataOutputStream output = new DataOutputStream(buffer);
            output.writeInt(MAGIC);
            writeMessage(output, packet.getMessageId());
            writeMessage(output, packet.getResponseFrom());
            writeAddress(output, packet.getSource());
            writeAddress(output, packet.getDestination());
            writeAddress(output, packet.getRespondTo());
            writeBytes(output, packet.getPayload());
            output.flush();
            if (buffer.size() > MAX_DATAGRAM_BYTES) {
                throw new IllegalArgumentException("Encoded UDP packet exceeds 65507 bytes");
            }
            return buffer.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot encode UDP packet", e);
        }
    }

    public static UdpPacket decode(byte[] bytes) {
        Objects.requireNonNull(bytes, "bytes");
        if (bytes.length > MAX_DATAGRAM_BYTES) {
            throw new IllegalArgumentException("Encoded UDP packet exceeds 65507 bytes");
        }
        try {
            DataInputStream input = new DataInputStream(new ByteArrayInputStream(bytes));
            if (input.readInt() != MAGIC) {
                throw new IllegalArgumentException("Unsupported UDP packet envelope");
            }
            UdpPacket packet = new UdpPacket();
            packet.setMessageId(readMessage(input));
            packet.setResponseFrom(readMessage(input));
            packet.setSource(readAddress(input));
            packet.setDestination(readAddress(input));
            packet.setRespondTo(readAddress(input));
            packet.setPayload(readBytes(input));
            if (input.available() != 0) {
                throw new IllegalArgumentException("Trailing data in UDP packet");
            }
            return packet;
        } catch (IOException e) {
            throw new IllegalArgumentException("Malformed UDP packet", e);
        }
    }

    private static void writeMessage(DataOutputStream output, MessageId message) throws IOException {
        output.writeBoolean(message != null);
        if (message != null) {
            writeAddress(output, message.source());
            output.writeInt(message.id());
            output.writeInt(message.attempt());
            output.writeInt(message.part());
            output.writeInt(message.numParts());
        }
    }

    private static MessageId readMessage(DataInputStream input) throws IOException {
        if (!readPresence(input)) {
            return null;
        }
        return new MessageId(readAddress(input), input.readInt(), input.readInt(),
            input.readInt(), input.readInt());
    }

    private static void writeAddress(DataOutputStream output, Address address) throws IOException {
        output.writeBoolean(address != null);
        if (address != null) {
            byte[] host = null;
            if (address.ip() != null) {
                try {
                    ByteBuffer encoded = StandardCharsets.UTF_8.newEncoder()
                        .encode(CharBuffer.wrap(address.ip()));
                    host = new byte[encoded.remaining()];
                    encoded.get(host);
                } catch (CharacterCodingException e) {
                    throw new IllegalArgumentException("Address contains invalid Unicode", e);
                }
            }
            writeBytes(output, host);
            output.writeInt(address.port());
        }
    }

    private static Address readAddress(DataInputStream input) throws IOException {
        if (!readPresence(input)) {
            return null;
        }
        byte[] host = readBytes(input);
        String ip = host == null ? null : StandardCharsets.UTF_8.newDecoder()
            .decode(ByteBuffer.wrap(host)).toString();
        return new Address(ip, input.readInt());
    }

    private static boolean readPresence(DataInputStream input) throws IOException {
        int flag = input.readUnsignedByte();
        if (flag > 1) {
            throw new IllegalArgumentException("Invalid UDP packet presence flag");
        }
        return flag == 1;
    }

    private static void writeBytes(DataOutputStream output, byte[] bytes) throws IOException {
        if (bytes != null && bytes.length > MAX_DATAGRAM_BYTES) {
            throw new IllegalArgumentException("UDP packet field exceeds datagram size limit");
        }
        output.writeInt(bytes == null ? -1 : bytes.length);
        if (bytes != null) {
            output.write(bytes);
        }
    }

    private static byte[] readBytes(DataInputStream input) throws IOException {
        int length = input.readInt();
        if (length == -1) {
            return null;
        }
        if (length < 0 || length > input.available()) {
            throw new IllegalArgumentException("Invalid UDP packet field length");
        }
        byte[] bytes = new byte[length];
        input.readFully(bytes);
        return bytes;
    }
}
