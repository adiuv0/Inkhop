# Inkhop

[![GitHub release](https://img.shields.io/github/v/release/adiuv0/Inkhop?include_prereleases&label=release)](https://github.com/adiuv0/Inkhop/releases)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)

Inkhop sends a web URL directly from an Android phone to the open page of a Supernote note over Bluetooth Low Energy. The phone may use cellular data and the Supernote does not need Wi-Fi or an internet connection.

The received URL is saved as a native external link inside the `.note` file. When the Supernote Partner app later transfers that file to the computer, a small companion plugin makes it a clickable web link in the Supernote Obsidian plugin, which itself stays unmodified.

## Current status

**Check your Supernote firmware first.** Supernote changed its plugin system in 2026,
and a plugin built for one side of that change does not run on the other. Inkhop
**0.8.1** is for current firmware (built for Chauvet 3.32.46, needs 3.30.45 or newer).
Inkhop **0.8.0** is only for the plugin-preview firmware from spring 2026. 0.8.1 passes
its automated tests but has not been used on a device yet; see its
[release notes](releases/0.8.1/RELEASE-NOTES.md).

The published release is the **0.8.0 public beta**, the first under the name Inkhop.
It adds pairing and encryption, author and title labels, receiving every waiting
link in one opening, the Obsidian companion plugin, and a much faster receive to the
0.5.0 beta. Pairing, labels, single links and several queued links were used on a
Pixel 11 Pro Fold and a Nomad in December 2026. Some security and recovery checks in
[docs/PUBLIC-BETA-CHECKLIST.md](docs/PUBLIC-BETA-CHECKLIST.md) are still open; the
[release notes](releases/0.8.0/RELEASE-NOTES.md) list what was and was not tested.

Features:

- Android share target and one-shot BLE URL sender
- durable phone outbox that survives app and Bluetooth interruptions
- Supernote plugin that receives automatically when opened, and keeps going until every waiting link (up to 25) is saved
- one full page read per opening, done while Bluetooth connects, and a cheap search for free space, so dense handwritten pages stay quick
- queued links are sent and placed in the order they were shared (phone 0.8.1 or newer)
- one Bluetooth connection for every queued link (phone and plugin 0.7.2 or newer)
- a direct Bluetooth channel (L2CAP) that skips GATT service discovery, with GATT as the fallback (0.8.0 or newer)
- native `.note` URL insertion on the current page
- automatic **Author, Article title** labels with the exact URL retained as the destination
- content-aware placement in the nearest clear space on the page
- automatic lasso selection so the new link can be repositioned immediately
- save/readback-confirmed delivery and journal-based interrupted-delivery recovery
- one-time trusted-device pairing and authenticated, encrypted BLE sessions
- exact URL preservation, including case, escaping, query strings, and fragments
- an Obsidian companion plugin that opens these links from `philips/supernote-obsidian-plugin` and adds them to its markdown export, without patching it

The 0.5.0 phone-to-Nomad transfer was tested without a shared network. Its physical
round trip took about 2.8 seconds; that timing does not cover the later metadata
lookup or secure handshake. With 0.8.0 on the same devices, a link was saved about two
seconds after opening the plugin on a nearly empty page and about three on a full
handwritten page. The measurements are in
[docs/PERFORMANCE-NOTES.md](docs/PERFORMANCE-NOTES.md).

## Everyday workflow

First install the phone app and the Supernote plugin together, tap **Pair a
Supernote / show code** on the phone, and enter its 32-character code in Inkhop on
the Supernote. This is one-time setup; existing system Bluetooth pairing alone is
not sufficient.

1. On the phone, use the browser's **Share** action and choose **Inkhop**.
2. Inkhop saves the item to its phone outbox and waits for the Supernote.
3. Open the destination note and page on the Supernote.
4. Open **Plugins → Inkhop**. Receiving starts automatically.
5. Inkhop inserts and saves the link, records a delivery receipt, confirms success to the phone, selects the link, and closes automatically. If more links are waiting on the phone, it receives them one after another first. Move the selected link with the lasso tool if desired.
6. Continue using the Supernote Partner app and the Obsidian Supernote plugin normally. Repositioning preserves the native external link and its Obsidian click target.

The phone removes an item only after an authenticated save confirmation or explicit
discard. A link that never reached a page, for example because the page was full, can
go to any other page. If Inkhop is interrupted while it is inserting, reopen the
original note/page and retry: the receiver checks its journal and saved link IDs before
inserting. If that page is gone, Inkhop offers to add the link to the open page instead.
Ambiguous state stops for attention.
Do not move/delete an unconfirmed insertion before retry. A full 100-item outbox
rejects new items explicitly instead of evicting an unsent link.

### Author and title labels

When sharing, the phone reads public HTTPS metadata, following Substack redirects,
and combines the byline with the article title. For example:
**Bentham's Bulldog, Insects Matter More Than People**. Publisher names are not
substituted for missing authors. Lookup has a six-second UI deadline; offline or
blocked pages fall back to the shared title, article slug, or hostname. You can edit
the label before the link is sent (tap **Send** to save the edit) or disable **Look up author and title online (phone data)**. The original
URL stays clickable and the Supernote remains offline. See [privacy details](docs/PRIVACY-AND-SECURITY.md).

Previously inserted links are unchanged. 0.6.0 and later do **not** communicate with
a 0.5.x peer; update both ends. Stored outbox items and completed receipts are preserved.

## Installation

Download the files attached to the [0.8.0 public-beta release](https://github.com/adiuv0/Inkhop/releases/tag/v0.8.0), then follow [docs/INSTALL.md](docs/INSTALL.md) for the phone, Supernote, and Obsidian steps. If you are coming from LinkBridge 0.5.0, read the upgrade notes in that release first.

Do not distribute an Android debug APK. Public phone builds must be created with `apps/phone/Build-SignedRelease.ps1` and a long-lived release-signing key.

## Public-beta limitations

- URLs are limited to 500 UTF-8 bytes.
- 0.8.0 adds the pairing and encryption that 0.5.x lacked. They have automated tests and were used on the test devices, but they have had no test against an unpaired device and no independent review.
- The phone outbox holds up to 100 links and refuses new ones when full rather than dropping old ones. One opening of the Supernote action receives every waiting link, up to 25, using one secure session per link. Three queued links were received this way on the test devices with 0.8.0.
- Placement uses native Android font measurement and padding, with a Unicode-safe shortened display label when needed. The Supernote renderer may differ; long/CJK/emoji labels still need physical checks.
- Partner-app synchronization was not modified; Inkhop relies on the user's existing sync workflow.
- The Obsidian companion relies on extension points the Supernote plugin marks as unstable. If a future Supernote plugin release changes them, links fall back to showing its usual "note not found" message until the companion is updated.

Before stable 1.0, complete physical adversarial testing and independent review of
the secure protocol; longer URLs remain future work. See [the protocol and limits](docs/SECURE-PROTOCOL.md).

## Verification

The repository includes a real Nomad fixture under `fixtures/supernote`. Parser and overlay regression tests cover exact external URL decoding and click behavior; the documented release pairing was also installed and round-trip tested on physical hardware.

To rebuild the Supernote package from `apps/supernote`:

```powershell
npm ci
npm test -- --runInBand
npm run lint
npx tsc --noEmit
npm run build:plugin
```

Initialize the permanent signing identity once (it is stored outside this repository), then build a signed phone release. The build script loads the Windows-protected signing configuration automatically:

```powershell
.\apps\phone\Initialize-ReleaseSigning.ps1
.\apps\phone\Build-SignedRelease.ps1
```

Back up the recovery credentials created by the initialization script in a separate password manager or encrypted store. Never commit the keystore or recovery files.

The Obsidian companion in `apps/obsidian-companion` replaces the older patched
compatibility bundle. To rebuild that legacy bundle, use
`tools/Build-ObsidianCompatibility.ps1`, which builds the pinned compatibility
viewer with its licenses, exact modified source, dependency source, and provenance.
Use `tools/Test-Packaging.ps1`, `tools/Test-ObsidianRestore.ps1`, and
`tools/test-obsidian-restore.sh` for release-script regression checks. GitHub Actions
checks the phone, Supernote, packaging, restore scripts, and the companion plugin;
no signing secrets are needed in CI. The legacy compatibility bundle is built by hand. The shared plugin packager also supports PowerShell 7 on Linux/macOS.

## Contributing and security

Bug reports and focused improvements are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) before opening a pull request. Please use test URLs and remove private note names, device addresses, and account information from diagnostics.

Do not open a public issue for a suspected security vulnerability. Follow [SECURITY.md](SECURITY.md) to report it privately through GitHub.

## License

Inkhop-authored code is [MIT](LICENSE). Third-party components retain their
licenses. The legacy Obsidian compatibility bundle combines the MIT viewer and a
GPL-3.0-or-later parser and is redistributed under GPL-3.0-or-later, with source
and notices included; it is not wholly MIT.
