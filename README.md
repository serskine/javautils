# javautils
Java Utilities

## Maven

The library requires Java 21 or later. Once a release has been published to
Maven Central, add it with the published version:

```xml
<dependency>
    <groupId>ca.mepcoinvestments</groupId>
    <artifactId>javautils</artifactId>
    <version>1.0.0</version>
</dependency>
```

### Publishing a release

Releases are uploaded to the [Central Publisher Portal](https://central.sonatype.com/)
by GitHub Actions and must be approved manually in the Portal. Before the first
release:

1. Register and verify the `ca.mepcoinvestments` namespace in the Portal. This
   requires control of the corresponding domain and DNS; see
   [namespace verification](https://central.sonatype.org/register/namespace/).
2. Generate a [Portal user token](https://central.sonatype.org/publish/generate-portal-token/).
3. Generate a passphrase-protected GPG signing key and publish its public key to
   a [Central-supported keyserver](https://central.sonatype.org/publish/requirements/gpg/).
   Store the private key and passphrase securely; never commit them.
4. Add repository Actions secrets `CENTRAL_USERNAME` and `CENTRAL_PASSWORD`
   containing the Portal token's username and password, `MAVEN_GPG_PRIVATE_KEY`
   containing the ASCII-armored exported private signing key, and
   `MAVEN_GPG_PASSPHRASE` containing its passphrase.

Set the POM to an unused, non-snapshot version and commit it. Create and publish
a GitHub release whose tag is `v` followed by that exact version, for example
`v1.0.0`. The workflow checks the tag, runs the Maven build and tests with Java
21, signs the POM and binary, source and Javadoc JARs, and uploads a deployment.
After the workflow succeeds, review the validated deployment in the Portal and
publish it there. Maven Central versions are immutable.

The release is blocked until the existing failing tests are fixed. In particular,
the SMTP test requires a local Mailpit service, and other unit tests currently
fail without it. The workflow intentionally does not skip test failures.

If a workflow fails or an upload's outcome is uncertain, inspect both the
workflow log and Portal deployments before retrying. Resolve or drop any
existing unpublished deployment as appropriate; never retry an already
published version. For a correction after publication, prepare a new version.
Ordinary local builds do not need release credentials: run `mvn verify` with
Java 21 or later. To build a signed bundle without uploading, configure a GPG
key and `MAVEN_GPG_PASSPHRASE`, then run
`mvn -B -Prelease -Dcentral.skipUpload=true deploy`; the bundle is written under
`target/central-publishing/`.

## UDP packet transport (`javautils.protocol`)

`UdpProtocol.send(UdpPacket)` sends the entire packet in a binary `UDP1` envelope to
`getDestination()`. All sending variables and its temporary socket are local to
the method; the socket is closed after sending and uses an ephemeral source port.
The method is protected and can be called through a subclass. The entire encoded
packet must fit within 65,507 bytes, including headers. Null and empty payloads
are distinct. `UdpPacketCodec.decode(datagramBytes)` reconstructs all fields.
Invalid destinations raise `IllegalArgumentException`, missing required values
raise `NullPointerException`, and resolution/socket failures raise
`UncheckedIOException`. Both message IDs (including source, ID, attempt, part,
and numParts), source, destination, respondTo, and payload are serialized.
Nullable fields are preserved. No automatic splitting or retries are performed;
Encoded source addresses are metadata, not authenticated
or necessarily equal to the actual UDP sender.

For requests expecting replies, set `respondTo` to a local reply address and
provide a unique message ID. `send()` binds and retains listeners on the requested
reply ports before sending, then records successfully sent requests in the
awaiting map. Listeners bind on all local interfaces; the advertised reply host
must route to this machine. Use only one polling/run thread per protocol and do
not mutate a pending request's headers.
The peer sets its response's `responseFrom` to the original message ID and sends
to the original `respondTo` address. The response's own `respondTo` is unrelated
to correlation.

`new UdpProtocol(timeoutMillis)` sets the total polling timeout across all reply
ports (default 100 ms, positive values only). `poll()` decodes a UDP1 response,
matches the full source/ID/attempt/part/numParts and receiving reply port, removes
the corresponding request, and returns the response. `Protocol.run()` calls
`onReceive()` once; override that handler to process replies. Unmatched responses
are logged and ignored until timeout. Malformed responses and I/O failures throw
explicit exceptions; timeout returns empty. Pending requests do not expire or
retry automatically. `close()` stops the run loop, unblocks polling, clears pending
requests, and releases every retained listener. Use try-with-resources.

`UDP1` uses big-endian integers: a four-byte magic, then messageId, responseFrom,
source, destination, respondTo, and payload. Addresses and message IDs have a
one-byte presence flag. Addresses contain a length-prefixed UTF-8 host and port;
message IDs contain an address followed by ID, attempt, part, and numParts.
Byte fields use a four-byte length (`-1` for null). The decoder rejects malformed
lengths, presence flags, UTF-8, part indices, truncated data, and trailing bytes.

`PacketProtocol.poll()` receives one UDP datagram per call and returns a complete
packet only after every message part arrives. Construct
the protocol with a `Parser<Payload>` and a caller-owned `DatagramSocket`. It sets
the socket's receive timeout to 100 ms and expects exclusive use for reception;
the caller closes the socket, directly or via `protocol.close()`. A timeout
or an incomplete message returns `Optional.empty()`. Other socket
failures throw `UncheckedIOException`; malformed or oversized packets throw
`IllegalArgumentException`. Exceptions from the payload parser propagate (a parser
that returns defaults instead of throwing retains that behavior).

Use `PacketParser<Payload>` directly for a single datagram that fits the wire
limit. For automatic splitting and reassembly, use `PacketProtocol.send()` and
`poll()` instead:

```java
PacketParser<String> codec = new PacketParser<>(textParser);
try (DatagramSocket socket = new DatagramSocket(localPort)) {
    PacketProtocol<String> protocol = new PacketProtocol<>(textParser, socket);
    byte[] bytes = codec.describe(packet).getBytes(StandardCharsets.UTF_8);
    socket.send(new DatagramPacket(bytes, bytes.length, destination, destinationPort));
    // A subclass calls poll(), or overrides onReceive() and isDone() for run().
}
```

Here `textParser` is a `javautils.parser.Parser<String>`, `packet` is a
`Packet<String>`, and `destination` is an `InetAddress`. Networking types are from
`java.net`; `StandardCharsets` is from `java.nio.charset`.

`PacketProtocol.send(packet)` serializes a payload once and sends one or more
datagrams of at most 1,200 UTF-8 envelope bytes to the
packet's destination using the protocol's socket. Destination and message ID
are required; reply address, response ID, and payload may be null:

```java
Address destinationAddress = new Address(destinationHost, destinationPort);
Packet<String> outgoing = new Packet<>(messageId, destinationAddress, text);
Packet<String> response = new Packet<>(messageId, destinationAddress, replyTo, responseTo, text);
Packet<String> notification = new Packet<>(messageId, destinationAddress, null);
// Inside a PacketProtocol subclass:
send(outgoing);
```

`send()` remains protected, like `poll()`. A destination with a nonempty host and
port 1..65535 is required for sending. Source, response, and reply
addresses do not determine routing. Resolution and send failures throw
`UncheckedIOException`; invalid destinations and oversized packets throw
`IllegalArgumentException`. Payload encoding failures propagate. Sending does not
acknowledge delivery or retry. It preserves source, ID, attempt, response ID,
reply address and destination, assigning part indices and a total part count
without mutating the input packet. A connected socket must
have the same remote endpoint as the packet's destination.

Alternatively, `new PacketProtocol<>(config)` creates its own socket, where
`config` is a `PacketProtocol.Config<Payload>` with `setPayloadParser(...)`,
`setListenPort(...)`, and `setSocketTimeout(...)`. The defaults are port 1000
and a 100 ms timeout; the payload parser is required. A timeout of zero blocks
indefinitely, and negative timeouts are rejected. Use try-with-resources on the
protocol to release its socket. `close()` also closes a caller-supplied socket
when that constructor is used; closing does not turn `isDone()` into true.

`MessageId(source, id, attempt)` defaults to `part=0, numParts=1`.
The five-argument constructor adds `part` and `numParts`, requiring
`0 <= part < numParts` and `numParts >= 1`. `send()` accepts complete messages
with `part=0, numParts=1`; it assigns wire part indices automatically.
A reassembled packet has `part=0` and the actual received `numParts`.
Use a fresh single-part MessageId when sending that payload again.

The `P4` wire envelope has exactly 18 fields separated by `|`, in this order:
version, source IP, source port, message ID, attempt, response source IP, response
source port, response ID, response attempt, reply IP, reply port, payload,
destination IP, destination port, part, numParts, response part, response numParts.
Both destination fields are required. `P5` uses the same fields but represents
an absent payload, requires an empty payload field, and must be single-part.
Legacy `P2` (present payload) and `P3` (absent payload) envelopes with 14 fields
remain readable with default part values of 0 and 1. `P1` is not accepted because
it lacks the required destination.
IP strings are UTF-8 encoded and then Base64url encoded without padding.
The payload parser's described string is encoded to UTF-8 once, split as raw
bytes, and each fragment is independently Base64url encoded without padding;
UTF-8 characters may span fragments. Integer fields use decimal text. An absent
response ID has four empty response fields and two empty response part fields;
an absent reply address has two empty fields.
An empty payload description in `P4` represents a present payload, not an absent
one. Partial metadata groups, missing required
metadata, invalid UTF-8, and ports outside 0..65535 are rejected. On receipt,
`payloadParser.parse(...)` reconstructs a present payload once from the complete
reassembled UTF-8 string. `PacketParser.parse()` alone decodes one envelope and
does not reassemble fragments; use `poll()` for multipart messages.
For absent payloads, neither `describe(...)` nor `parse(...)` is called on the
payload parser. `getPayload()`, `replyTo()`, and `responseId()` return `Optional`;
`destination()` returns the required address directly. A parser returning null
for a present payload (or its description) is rejected, so absence is never
silently substituted for a present payload.

Each encoded envelope must fit within **65,507 UTF-8 bytes**; automatic sends
use the smaller 1,200-byte limit including metadata. The described payload may
contain at most **16 MiB of UTF-8 bytes** and at most **65,536 parts**.
Metadata that leaves no room for payload bytes is rejected before sending.

Reassembly accepts out-of-order parts and identical duplicates while a message
is pending. Messages are grouped by actual UDP sender endpoint, source address,
message ID, and attempt; use unique IDs/attempts for distinct transmissions.
All other metadata must agree across parts. Conflicting duplicate parts or
metadata raise `IllegalArgumentException` and discard that incomplete message.
Empty multipart fragments and excessive part counts are rejected.
Buffering is limited to **64 incomplete messages** and **16 MiB of aggregate
payload bytes**. Capacity failures raise `IllegalStateException`; a byte-limit
failure discards the affected incomplete message. Incomplete messages expire
**30 seconds after first arrival**, without extension by duplicates; expiry
discards expired messages and raises `IllegalStateException` on the next poll
or receive timeout. A socket configured to block indefinitely cannot check expiry
until receive returns. Closing releases buffered parts.
There is no retransmission, replay protection, or exactly-once delivery: late
duplicates after completion may start another incomplete message.

`onReceive()` remains a stub, and `isDone()` still returns false:
override the lifecycle methods before using `run()`. UDP does not guarantee
delivery or ordering. Packet metadata is untrusted transmitted data, not an
authenticated identity or verification of the datagram's sender.

## Secure text channel (`javautils.securechannel`)

Encrypted, mutually authenticated, two-way communication of text over any untrusted text transport.
All crypto primitives (SHA-256, HMAC, HKDF, ChaCha20-Poly1305, X25519) are implemented from scratch in
`javautils.crypto` with no third-party libraries.

> **Educational implementation.** The primitives are verified against RFC test vectors, but they are
> not constant-time (`BigInteger` math) and have not been audited. Prefer the JDK/BouncyCastle for production.

### Protocol `SC1`
- Handshake: `Noise_KK_25519_ChaChaPoly_SHA256`. Each peer has a long-term X25519 key pair and knows the
  peer's public key in advance. This provides mutual authentication, forward secrecy and key confirmation.
- Wire frames (one text line each): `SC1.H1.<base64url>`, `SC1.H2.<base64url>` (handshake) and
  `SC1.D.<base64url>` (encrypted data, implicit 64-bit counter nonce; one key per direction).
- Long messages are split into authenticated chunks. Closing the session sends an authenticated close frame,
  so the receiver can detect when an attacker cuts off the end of the stream.
- Tampering, replay, reordering, dropped frames or malformed input raise `ProtocolException`, and the session becomes permanently unusable.

### Usage
```java
X25519KeyPair alice = X25519KeyPair.generate();   // share alice.publicKeyBase64() with Bob out of band
X25519KeyPair bob = X25519KeyPair.generate();

// Implement TextChannel over your transport (InMemoryTextChannel is provided for tests).
SecureSession a = SecureSession.initiate(channelA, alice, bob.publicKey());   // Bob concurrently calls respond(...)
a.sendText("hello");
String reply = a.receiveText();        // null once the peer has closed

try (Writer w = a.openMessageWriter()) { w.write("streamed text..."); }
try (Reader r = a.openMessageReader()) { /* read one streamed message */ }
a.close();
```