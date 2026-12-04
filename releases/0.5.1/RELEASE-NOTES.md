# LinkBridge phone 0.5.1 — local test candidate

Not published or installed. Only the phone app changes; retain the existing 0.5.0 Supernote plugin and Obsidian compatibility setup.

## Changes

- Missing article titles are fetched from public HTTPS metadata, following redirects such as Substack's shared links.
- Supplied titles and manual edits are preserved. Offline/blocked pages use an article slug or hostname; lookup never prevents sending.
- Online lookup can be disabled. It uses the phone's internet connection and does not require internet on the Supernote.
- Phone-side stale Bluetooth callbacks and delayed activity-close actions cannot interfere with a newer send.
- Activity recreation does not enqueue the same share twice. Valid URL punctuation is no longer stripped.

Existing links already stored in notes are not renamed by this update.

## Artifact

`LinkBridgePhone-0.5.1.apk` — versionCode 5, signed with the same long-lived key as 0.5.0.

SHA-256: `652A6599E94CDEF297C8808B6CFF13A33B71905F7A5BA29D7DFD76915404A6B8`

## Verified

- 34 deterministic phone tests, Android lint (warnings, no errors), signed release build, and signature verification.
- Live title resolution using both numeric Substack redirects and `open.substack.com` article links. Requests remain best-effort; one intermediate probe fell back without metadata.
- Existing Supernote checks: 13 tests, typecheck, lint.
- Existing local Obsidian working copy: 222 tests; not a rebuilt compatibility artifact.

## Before publishing

1. Update the phone in place; do not uninstall or erase its outbox.
2. Share a real article, confirm its title, transfer over cellular + Bluetooth with Supernote Wi-Fi off, and check the saved native link and original click target.
3. Verify manual title editing, disabled lookup, phone-offline fallback, Stop/Discard during lookup, and back-to-back shares.
4. Check long-title placement and lasso movement on the Nomad.
5. Address the save-result and retry findings in [the review](../../docs/CODE-REVIEW-2026-09-21.md) before treating the pair as a new public release. This phone update does not fix those receiver-side issues.
