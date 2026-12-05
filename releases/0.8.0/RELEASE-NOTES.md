# Inkhop 0.8.0 public beta

The second public beta, and the first under the name Inkhop. The project was called
LinkBridge until this release.

Inkhop sends a web link from an Android phone straight to the open page of a
Supernote note over Bluetooth. The Supernote needs no Wi-Fi or internet connection.

## What is new since 0.5.0

- **Pairing and encryption.** The phone and the Supernote are paired once with a
  32-character code. After that, links and save confirmations are authenticated and
  encrypted, and a device without the code gets nothing.
- **Author and title labels.** The phone looks up the article's author and title and
  uses them as the link's label, for example *Author, Article title*. The lookup uses
  the phone's internet connection and can be turned off.
- **Every waiting link in one go.** Opening the plugin once receives all links
  waiting on the phone, up to 25.
- **Much faster receiving.** A direct Bluetooth channel (L2CAP) skips the service
  discovery that a normal Bluetooth LE connection needs, and the plugin reads the page
  while Bluetooth connects. On the test devices a link was saved about two seconds
  after opening the plugin on a nearly empty page, and three queued links were saved in
  about five seconds on a full handwritten page.
- **Safer saving.** A link is confirmed to the phone only after the note was saved
  and the link was read back from the file. An interrupted delivery is recovered from
  a journal without inserting the link twice. A full phone outbox refuses new links
  instead of dropping old ones.
- **Obsidian companion plugin.** A small plugin next to the unmodified Supernote
  Obsidian plugin makes the links clickable and adds them to its markdown export. It
  replaces the patched compatibility bundle from 0.5.0.

## Downloads

- `InkhopPhone-0.8.0.apk`: the Android app (share target and Bluetooth sender).
- `InkhopSupernote-0.8.0.snplg`: the Supernote plugin package.
- `main.js` and `manifest.json`: the Obsidian companion plugin, version 0.1.0.
- `CHECKSUMS-SHA256.txt`: SHA-256 hashes of the four files above.

The APK and the plugin package are the exact files that were installed and timed on
the test devices. The APK is signed with the project's permanent release key.

Read the [installation guide](https://github.com/adiuv0/Inkhop/blob/main/docs/INSTALL.md)
before installing. The Supernote plugin-preview firmware is required.

## Upgrading from LinkBridge 0.5.0

- 0.8.0 does not talk to 0.5.x. Update the phone and the Supernote together.
- The phone app has a new application ID, so it installs next to LinkBridge instead
  of replacing it. Send or note any links still waiting in LinkBridge, then uninstall
  it.
- The Supernote plugin upgrades in place.
- Pair once: tap **Pair a Supernote / show code** on the phone and enter the code in
  Inkhop on the Supernote.
- In Obsidian, restore the unpatched Supernote plugin (or reinstall it from Community
  plugins), then add the companion.

## What was tested

On a Pixel 11 Pro Fold (Android 17) and a Supernote Nomad (plugin-preview firmware
`Chauvet.E103.2605211001.2352_beta`):

- pairing with a new code;
- author and title labels on shared articles;
- single links and three queued links, received over the direct channel, with the
  timings recorded in
  [docs/PERFORMANCE-NOTES.md](https://github.com/adiuv0/Inkhop/blob/main/docs/PERFORMANCE-NOTES.md).

Automated: 71 phone tests (one network-dependent test is skipped by default), 50
Supernote plugin tests, 11 native Bluetooth session tests and 10 companion tests pass,
along with type checks, lint and packaging checks.

Not yet tested on real hardware:

- a separate, unpaired Bluetooth device trying to read or confirm a link;
- recovery of a delivery that is interrupted between the save and the confirmation;
- the automatic fallback from the direct channel to the older connection;
- the Obsidian companion in a desktop vault for this release (it is tested against a
  real Nomad note file in its automated tests);
- other phones and other Supernote models.

## Important beta limitations

- The pairing and encryption design has automated tests but no independent security
  review. Do not rely on it for secret or credential-bearing links in a hostile radio
  environment. See the
  [protocol and its limits](https://github.com/adiuv0/Inkhop/blob/main/docs/SECURE-PROTOCOL.md)
  and the
  [privacy and security notes](https://github.com/adiuv0/Inkhop/blob/main/docs/PRIVACY-AND-SECURITY.md).
- Supernote plugin support is a preview feature. Stable firmware may not have the
  Plugins page.
- Links are limited to 500 bytes.
- The author and title lookup contacts the article's site from the phone. Turn it
  off in the app if you do not want that.
