# Inkhop secure BLE protocol v2 (introduced in the 0.6.0 candidate)

The project was called LinkBridge when this protocol was designed. The quoted
`LinkBridge v2 …` labels below are protocol constants and keep that name, so 0.6.0
and later builds interoperate regardless of what the apps are called.

Both phone and Supernote must be upgraded together. Version 1 plaintext peers
are deliberately incompatible; there is no automatic downgrade. Stored v1 phone
outbox items and Supernote completed-delivery IDs migrate without deleting data.

## Pair once

The phone generates a cryptographically random 128-bit shared secret and shows
it as 32 hexadecimal characters in eight groups. Enter that code locally on the
Supernote. It is a secret, not a short guessable PIN or a Bluetooth device address.
The phone hides its code dialog from screenshots. Do not photograph or publish it.
Both sides wrap the secret with a device-local Android Keystore AES-256-GCM key.
Replacing the phone code revokes the old pairing and requires entering the new
code on the Supernote; it does not clear the outbox or delivery journal.

## Discovery and session authentication

Service UUID: `7e57b001-6e88-4a5c-9f8b-7f9b46351a10`. Characteristics use the same
suffix and prefixes `7e57b002` through `7e57b007` for challenge, authentication,
metadata, URL prefix, URL suffix, and acknowledgement respectively.

The scan response includes the first eight bytes of
`HMAC-SHA256(secret, "LinkBridge v2 discovery")`. The receiver filters for this
identifier. It is an observable, stable discovery hint, **not authentication**.

1. Phone supplies `0x02 || serverNonce[32]`, fresh for each connected peer.
2. Supernote creates a fresh `clientNonce[32]` and writes
   `0x02 || clientNonce || HMAC-SHA256(secret, "LinkBridge v2 authenticate" || challenge || clientNonce)`.
3. Phone compares the proof in constant time. Each challenge can be tried once.
4. Both derive a 32-byte session key with HKDF-SHA256: input key = shared secret,
   salt = serverNonce, info = UTF-8 `"LinkBridge v2 session"` followed by clientNonce.
5. Phone exposes only encrypted link records after authentication. Successful
   authenticated decryption proves possession of the same secret to the receiver.

An untrusted peer can read a random challenge, but not the link. At most four
peer challenges are retained by the phone and they expire after 60 seconds.
Each Supernote receive owns its callbacks, GATT identity, promises, and timers.
Events from closed sessions are ignored before touching active state.

## Record format

AES-256-GCM with a fresh random 96-bit nonce and 128-bit tag:
`0x02 || nonce[12] || ciphertext || tag[16]`. Maximum cleartext is 483 bytes
(512-byte ATT value minus 29 bytes overhead). AAD is UTF-8 `"LinkBridge v2 "`
followed by one of these direction-specific purposes:

- `phone/metadata`: JSON `{v:2,id,title,createdAt,remaining}`; title truncated at Unicode boundaries if needed.
  `remaining` (0.7.0 and later, optional) is how many more links the phone still holds. The
  receiver uses it to start another session for the next link; a missing value means none.
  `keep` (0.7.2 and later, optional) set to 1 means the phone keeps the connection open
  after a valid ACK, moves to its next link, and answers a new CHALLENGE read on the same
  connection with a fresh handshake. Until that link is ready it answers CHALLENGE with
  an error, and the receiver retries. The receiver keeps the connection only if `keep` is
  1 and `remaining` is above zero; otherwise, or if the kept connection fails before a link
  arrives, it disconnects and scans as before. Every link still uses its own handshake,
  nonces and keys.
- `phone/url-0`, `phone/url-1`: first 250 and remaining UTF-8 bytes of the exact URL,
  respectively. Join bytes before decoding. Total URL limit remains 500 bytes. Since
  0.8.1 both ends accept the same addresses (`WebAddress.java`): http or https, a host,
  and no spaces or control characters. Characters that browsers accept but RFC 3986 does
  not, such as `|`, are passed on unchanged.
- `supernote/ack`: JSON `{v:2,id,status:"saved"}`.

Phone ciphertext is cached for consistent long/offset reads. Server/client random
nonces bind records to a fresh connection. Purposes prevent swapping record roles
or directions. No URL is released or acknowledged using a v1/plaintext fallback.
The receiver requests MTU 517, requires at least 128, and bounds writes by the
actual negotiated MTU. Readable records use GATT long reads when necessary.

## Direct channel (L2CAP), 0.8.0 and later

A GATT client has to discover the server's attribute database before it can read
anything. The phone's database holds the services of every app on the phone, so on
the Nomad that discovery takes about three seconds on every connection (see
[PERFORMANCE-NOTES.md](PERFORMANCE-NOTES.md)). From 0.8.0 the phone also listens on
an LE L2CAP connection-oriented channel, which has no attribute database.

**Discovery.** The scan response's service data becomes the eight-byte discovery
hint followed by the channel's PSM as two big-endian bytes. Scan filters compare a
prefix, so receivers that only know the hint still find the phone and use GATT. A
phone that cannot open the channel advertises the hint alone.

**Protection.** The channel is opened without Bluetooth-level pairing or
encryption. It relies on the same application-level handshake and sealed records as
GATT: the challenge is the only thing sent in clear, and a peer without the pairing
secret gets nothing else. The purposes, payloads and limits of the records are
unchanged.

**Framing.** `type[1] || length[2, big-endian] || payload`, with a payload of at
most 512 bytes:

| Type | Direction | Payload |
| --- | --- | --- |
| 1 | phone to Supernote | challenge, `0x02 \|\| serverNonce[32]` |
| 2 | Supernote to phone | authentication, as written to the GATT characteristic |
| 3, 4, 5 | phone to Supernote | sealed metadata, URL prefix and URL suffix records |
| 6 | Supernote to phone | sealed acknowledgement |
| 7 | phone to Supernote | one byte, `1` when the acknowledgement was accepted |

**Sequence.** The phone sends a challenge as soon as a link is ready. The Supernote
answers with its proof, the phone sends the three records, and the Supernote saves
the link and sends the acknowledgement. The phone answers with the result. If more
links are waiting, the phone sends a new challenge on the same channel when the next
one is ready, and that link gets its own handshake and keys. Otherwise the Supernote
closes the channel.

**Limits.** The phone serves at most four peers, a challenge expires after 60
seconds, and a wrong proof or a malformed frame closes the channel.

**Fallback.** If the channel is not open within three seconds, or fails before a
link has arrived, the receiver connects to the same phone over GATT. After two such
failures in a row it skips the channel for twelve hours. A link received over the
channel, or a new pairing code, clears that. If the channel drops after a link has
arrived, the delivery is retried like any interrupted delivery.
## Save and retry protocol

Before insertion, flush the note, choose a clear spot, and only then durably journal
the item ID, URL, original file/page, and IDs of links to that URL already on the page.
A page without room, or closing the plugin while it looks for a spot, therefore leaves
no journal, and the link can go to another page. After insertion,
require `{success:true,result:true}` from note save and read back exactly one new
matching link ID. Since plugin 0.7.1 the readback fetches just the one element that
the saved page gained, and rereads the whole page whenever the page did not grow by
exactly that one link. Only then atomically replace the pending journal with a saved
ID and send the authenticated ACK. The phone removes its item only after
validating that ACK and successfully committing the outbox update.

An interrupted delivery first revisits the journal's original page. Zero new
matching links allows insertion, and if that turns out to be impossible before the
device was asked to insert anything, the journal is dropped; exactly one is recovered without insertion;
multiple matches, missing identity data, wrong page, or corrupt storage stop with
an actionable message. A completed receipt allows ACK retry from any page.
When another page is open, the plugin names the original one and offers **Add to this
page instead**, which drops the pending journal. This is the one step that can lead to
a second copy, and only if the link did reach the original page; it is never automatic.
Pending journals retain the URL/file/page until recovery completes or is abandoned. Completed
receipts keep only IDs and are not evicted. Clearing app/plugin data removes these
recovery guarantees. Do not manually move/delete an unconfirmed link before retry.

## Limits and test boundary

This is an application-level pre-shared-key protocol, not a standardized BLE
secure-channel profile, and it has not received an independent cryptographic audit.
It does not provide forward secrecy, distance bounding, or radio denial-of-service
protection. Relays, traffic timing, the stable discovery identifier, a compromised
paired device, someone who learns the code, and malicious plugins sharing the
Supernote host sandbox remain outside its protection. Notes and queued URLs are
not additionally encrypted at rest by Inkhop; device/storage protection applies.

Automated tests cover an RFC 5869 key-derivation vector, matching/wrong secrets,
authentication replay, cross-session replay, altered ciphertext, wrong record
purpose, bounds, cancellation, stale callbacks, and save/receipt failure recovery.
Physical interoperability, Keystore behavior on current firmware, negotiated
long reads, and rejection of a separate untrusted radio peer remain release gates.

References: [RFC 5869](https://www.rfc-editor.org/rfc/rfc5869.html),
[Android cryptography guidance](https://developer.android.com/privacy-and-security/cryptography).
