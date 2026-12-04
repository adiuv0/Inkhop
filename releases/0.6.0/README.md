# LinkBridge 0.6.0 — unpublished test candidate

Installed as upgrades on the attached Pixel and Nomad on 2026-09-23; not published.
Pairing and end-to-end physical validation are still pending. Both devices must be upgraded together;
0.5.x peers intentionally cannot communicate with the new encrypted protocol.
Existing notes, phone outbox, and saved receipt IDs are preserved by upgrades.

## Changes

- Shared article labels automatically use **Author, Article title**, without
  quotation marks. The supplied public Substack example resolves to
  **Bentham's Bulldog, Insects Matter More Than People**. This was verified live
  with the Java HTTP client used on Android. The original shared URL is unchanged.
  Missing/blocked metadata has a safe title/slug/hostname fallback; the phone's
  optional lookup can be disabled. Previously inserted labels are not rewritten.
- Pair once using the phone's 32-character secret code. Subsequent shares remain
  automatic. Link content and save confirmations are authenticated/encrypted;
  unpaired peers cannot fetch the URL through the app protocol. Both apps use
  Android Keystore for the pairing secret. See the explicit security limits in
  [SECURE-PROTOCOL.md](../../docs/SECURE-PROTOCOL.md).
- Save must return true and the inserted link must be read back before confirmation.
  A pre-insertion journal reconciles interrupted deliveries on the original page.
  Ambiguous cases stop with recovery instructions instead of blindly inserting.
- Isolated Bluetooth sessions ignore old callbacks; cancellation settles pending
  receive and confirmation operations. A full phone outbox no longer evicts links.
- Native text measurement replaces width estimation. Long labels use a shortened
  display while preserving the bounded full label and exact clickable destination.
- Obsidian rollback preserves current settings. Its rev2 compatibility ZIP includes
  the GPL parser license, upstream MIT license, exact patched source, runtime
  dependency source/notices, and build provenance. Older public archives are unchanged.
- Packaging rejects failed/incomplete/stale native builds. CI definitions cover
  app tests, native tests, lint/types, packaging, rollback, and compatibility builds.

## Verification

- Phone: **53 deterministic tests passed**, one network-dependent test skipped in
  normal builds; that live test was run separately and passed with the exact
  author/title above. Release lint: 0 errors, 33 warnings. Signed APK verified
  against the existing release identity.
- Supernote: **22 JavaScript tests and 4 native session tests passed**; TypeScript
  and ESLint passed. Package validated for bundle/config/native classes and contents.
- Compatibility viewer: **222 tests passed**; parser: **192 tests passed** from
  pinned, patched source. Builds/lint passed (viewer has one upstream UI warning).
  Production dependency audits report zero advisories at the time of this check.
  Full parser tests require `--pool=forks --maxWorkers=2` on this Windows/Node host;
  the default threaded pool exited early, so the build script uses forks explicitly.
- PowerShell and POSIX restore regression checks passed; packaging failure
  injection passed. Clean dependency installs exercised locally. Hosted CI has
  not run because no changes were pushed.
- Supernote's SDK-constrained Metro/image-size build-tool advisories remain
  documented; this is not an all-dependencies-clean or independent security audit.

## Required device checks before publication

No USB devices were attached during the initial implementation. On 2026-09-23,
both devices were attached, all three artifact checksums were verified, the signed
phone APK was upgraded successfully from 0.5.0 to 0.6.0, and the Supernote plugin
manager confirmed its upgrade to 0.6.0. The phone retained its existing queued
item and displayed a pairing code. Supernote Wi-Fi was off and Bluetooth on.
These checks do not yet establish successful pairing or link delivery.

Pairing/Keystore on the
preview firmware, encrypted GATT long reads, link UUID persistence across a real
save/restart, native label fit, and a separate untrusted BLE device still need
physical validation. Do not describe automated tests as physical certification.

Install the signed phone APK and Supernote package as upgrades, pair once, then
share the example link with the phone on cellular and the Supernote Wi-Fi off.
Move the selected link, sync through Partner, and verify both its label and exact
click target in Obsidian. Test interrupted confirmation and reopen the original
page for recovery before moving an unconfirmed insertion.

Full change evidence: [code review and implementation addendum](../../docs/CODE-REVIEW-2026-09-21.md).
