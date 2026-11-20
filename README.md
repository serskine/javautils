# javautils
Java Utilities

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