# Privacy and security

## Data flow

Inkhop transfers the shared URL and article title directly from the Android phone to the Supernote over a short-lived Bluetooth Low Energy connection. It does not use a relay, cloud service, shared LAN, analytics service, or Inkhop account.

Since 0.8.0, the first published version with it, the phone app has internet permission for optional author/title lookup.
Every new share can request its HTTPS page, even when the sharing app supplies a
title, to obtain the author. It follows up to five HTTPS redirects and reads title
metadata plus author/byline metadata or article JSON-LD. This contacts the publisher
and redirect services directly, exposing the requested URL and phone IP address to
them. No Inkhop server, analytics, browser cookies, or login session is involved;
scripts, images, and other page resources are not loaded.

Turn off **Look up author and title online (phone data)** to disable these requests.
Manual label edits are preserved. The UI waits at most six seconds, reads at most
256 KiB per response, and falls back to the supplied title, article slug, or hostname
when offline, blocked, or handling plain HTTP. A network operation may take time to
unwind after UI cancellation; its late result cannot send a stopped/discarded item.
The original URL remains the BLE payload and note destination. Redirects only find
metadata. The Supernote still needs no internet access. An absent author is not
guessed from the publication name.

Pending links are stored in the app's private local preferences until the Supernote confirms that the note was saved. Android backup is disabled for the app. The released 0.5.0 phone build has no internet permission.

Since 0.8.0, the Supernote plugin stores a recovery journal containing a pending item's
URL, note path, page, and pre-existing matching link IDs. Successful save/readback
atomically replaces that entry with a completed item ID; completed IDs are retained
without eviction. Failed/interrupted deliveries keep the journal for recovery.
Clearing plugin/host app data destroys that state. The URL also becomes part of the
destination `.note` file, as intended, and is later transferred by the user's
existing Partner-app workflow. Queue, journal, and notes rely on device/storage
protection; Inkhop does not add encryption at rest to these contents.

Since 0.8.1, the Supernote plugin asks for permission to read and write files, which current firmware requires. It uses them only for the note that is open.

Release packaging removes an upstream Supernote SDK debug statement that would otherwise print API parameters such as URLs, titles, and note paths to the device log. The SDK used since 0.8.1 no longer has it, and the packaging step stays as a safeguard.

## The earlier 0.5.0 beta

The 0.5.0 beta does not authenticate the nearby phone at the application layer. The service is advertised only while a link is waiting, and the Supernote scans only while its action is open, which keeps the exposure window short. Nevertheless, a sufficiently close device could theoretically impersonate one side, inject a link, or observe an unprotected Bluetooth session.

Do not use 0.5.0 for secret, credential-bearing, medical, legal, or otherwise sensitive URLs in a hostile radio environment. 0.8.0 replaces this with the pairing and encrypted sessions described next. They have not yet been tested against an unpaired device or independently reviewed, so the same caution applies until they have.

## Security in 0.8.0

One-time setup exchanges a random 128-bit secret as a 32-character code entered
locally on the Supernote. Both devices wrap it using Android Keystore. The code
must remain private; replacing it revokes the old pairing without clearing notes
or queued links. Both apps must be 0.6.0 or newer. There is no plaintext fallback.

Each BLE connection authenticates possession of the secret and derives a fresh
session key. URLs, labels, and save acknowledgements use AES-GCM authenticated
encryption. The stable discovery hint and traffic timing are still observable.
This does not prevent radio denial of service, relay, or a compromised paired
device, and has no forward secrecy. Supernote plugins run in a shared host trust
boundary: do not install untrusted plugins alongside Inkhop.

These changes have automated tests but no independent cryptographic audit or
physical untrusted-peer test yet. Keep the public-beta caution until those release
gates are met. See [protocol, recovery rules, and limitations](SECURE-PROTOCOL.md).

## Responsible reporting

Report suspected security problems through the repository's private vulnerability-reporting flow described in [SECURITY.md](../SECURITY.md). Do not post exploit details in a public issue.
