# LinkBridge code review — 2026-09-21

Baseline: `babec10` (0.5.0 public beta). This review distinguishes changes made in the phone-only 0.5.1 candidate from findings left for a separate follow-up. Nothing was published or installed during this review.

## Assessment

Keep the architecture: phone share target → BLE → native Supernote link → existing Partner/Obsidian workflow. It fits the offline-Supernote requirement; a rewrite is unnecessary. However, the delivery guarantees are stronger in the UI/docs than in the implementation. Prioritize save-result handling, retry recovery, and receiver session isolation before adding more features. Authentication remains the principal public-use security boundary.

## Remaining findings

**Follow-up status (0.6.0 candidate):** All seven changes below are implemented
locally. This section preserves the original evidence against 0.5.0; it is not a
list of still-unfixed code defects. See the candidate release notes and the
verification addendum below. Physical validation remains outstanding.

### 1. P1 — A failed note save can still be acknowledged as successful

`apps/supernote/App.tsx:413` calls `getApiResult<boolean>(saveCurrentNote())` but discards the returned boolean. `getApiResult` at line 73 only checks the outer `success` field. The installed SDK explicitly documents `result: false` as a failed save in `PluginNoteAPI.ts:262`. Consequently `{success:true,result:false}` proceeds to record a receipt and acknowledge the phone, which removes its durable queued copy despite the failed save.

Change: require an explicit successful save result before recording a receipt/ACK. Add a test for a successful API envelope containing `false`, not only a rejected promise. Also account for the already-inserted in-memory link when retrying after a save failure (see next finding).

### 2. P2 — Receipt failure is incorrectly presented as a safe deduplicated retry

`apps/supernote/delivery.ts:34` inserts/saves before `recordReceipt`. If receipt persistence fails or the process dies in that gap, the note contains the link but the next attempt finds no receipt and inserts again. `App.tsx:518` treats all `linkSaved` errors as lost acknowledgements and tells the user to reopen for a safe retry. A local failure-injection run with `recordReceipt` returning false produced **two insertions in two attempts**. The existing lost-ACK test covers a successfully persisted receipt, not this case.

Change: distinguish saved-with-receipt from saved-without-receipt in errors and UI. Introduce a recoverable delivery journal with note/page/inserted-element identity, and reconcile ambiguous insertion/save outcomes before retrying. Merely recording a receipt before insertion is unsafe too: a crash could then suppress a link never saved.

### 3. P2 — Late receiver callbacks can alter a subsequent transfer

`apps/supernote/android/app/src/main/java/com/linkbridgesupernote/LinkBridgeProbeModule.kt:476` uses one shared callback and mutable receive state. `onConnectionStateChange` handles errors before checking GATT identity; `onMtuChanged`, `onServicesDiscovered`, and `onCharacteristicRead` do not consistently reject callbacks from old GATT objects. After timeout/cancellation and retry, an old error can fail the new promise; an old read can overwrite new metadata. `closeReceiveSession` at line 677 also does not settle/clear `receiveAckPromise` when cancellation closes a session during ACK.

Change: serialize receiver state, give every scan/GATT session a generation, reject stale events before touching any state, and settle all pending promises exactly once. Add native timeout → retry → stale callback tests. The corresponding phone-side issue was fixed in this candidate; the Kotlin receiver is unchanged.

### 4. P1 for stable/public-sensitive use — Neither peer is authenticated

The phone exposes plain `PERMISSION_READ`/`PERMISSION_WRITE` characteristics and the receiver connects to the first matching advertised service (`LinkBridgeProbeModule.kt:277,455`). A service UUID is not proof of device identity. A nearby unrelated device can receive or inject a URL, or impersonate a save confirmation. Being paired in system Bluetooth settings does not make these GATT permissions authenticated. This is already disclosed in the beta security policy; it is not a newly introduced regression.

Change: add explicit trusted-peer onboarding and authenticated/encrypted delivery with replay protection. Keep the public beta warning until physical tests establish that a second, untrusted device is rejected.

### 5. P2 — Filling the outbox silently discards an unsent link

`apps/phone/app/src/main/java/com/emilianozazueta/linkbridge/LinkOutbox.java:41` truncates the oldest entries after adding item 101, then reports success. This contradicts the advertised rule that links leave the queue only after save confirmation or explicit discard.

Change: reject a new item when full with an actionable message, or offer an explicit discard choice. Keep updates to an existing ID allowed at capacity. Cover 100 → 101 items in tests. Also return a mutable empty list for empty preference values; `Collections.emptyList()` currently makes `enqueue` fail on an empty-string preference.

### 6. P2 — Restore rolls back user settings as well as plugin binaries

`releases/0.5.0/obsidian-compatibility-3.1.2/Restore-PreviousObsidianPlugin.ps1:32` and `restore-previous-obsidian-plugin.sh:31` copy every backed-up file over the live plugin directory. Because installation backed up the whole directory, this includes `data.json`. Settings changed after installation are silently replaced when the user asks only to undo compatibility code.

Change: restore only `main.js`, `manifest.json`, and `styles.css`, preserving current settings. Offer full-state recovery as a separately explained option. Validate all restore sources before copying.

### 7. P2 — Supernote packaging continues after a native build failure

`apps/supernote/buildPlugin.ps1:1222` logs a failed Gradle build or APK copy but still reaches `.snplg` packaging. This can produce an apparently usable archive without the required native module, or with stale native output. `Copy-ApkAndUpdateConfig` also chooses the first matching custom APK rather than the explicit output of the requested variant.

Change: fail with a nonzero exit code on any required build/copy failure, require the exact expected artifact, and validate archive contents before declaring success. Add a failure-injection packaging check; lint/typechecking cannot detect this.

## Release/documentation issues

- The inspected 0.5.0 Obsidian compatibility ZIP contains only binaries, installers, and README; no LICENSE/NOTICE/source archive. The parser's local `package.json` identifies `GPL-3.0-or-later` and its LICENSE is GPLv3. Root LinkBridge MIT licensing does not relicense upstream dependencies. Audit and include the applicable third-party notices and corresponding-source delivery before another compatibility redistribution; do not describe that combined bundle as wholly MIT. The new phone parser's jsoup MIT notice is included in APK assets.
- The local ignored Obsidian checkout reports version 2.9.1 while the shipped compatibility bundle identifies 3.1.2. Tests of this working copy do not, by themselves, verify the shipped binary. Preserve pinned source/build provenance for release assets.
- There is no checked-in automated CI gate. Add phone tests/lint, Supernote tests/typecheck/lint, and artifact validation once the findings above are addressed.
- Placement uses an estimated text width and fixed height, not native font measurement. README's claim about the “actual rendered link” is stronger than the code supports. Long/CJK/emoji titles and dense handwriting need device checks, particularly now that real article titles replace short hostnames.

## Changes made in the phone-only candidate

- Read share subject, share preview title, and short accompanying text.
- Fetch missing titles over HTTPS, follow bounded redirects, prefer Open Graph → Twitter → HTML title, and decode HTML entities with jsoup 1.23.2.
- Keep the original URL, item ID, and creation time unchanged when enriching a queued item.
- Provide a six-second UI deadline, bounded response size, anonymous requests, HTTPS-only redirects, and offline slug/hostname fallback. No Supernote network access is added.
- Add a persistent opt-out and preserve manual edits. Cancel stale results after Stop, Discard, replacement, timeout, or activity destruction.
- Guard phone Bluetooth callbacks and delayed success-close actions with a per-transport generation, cancel pending advertising starts, and handle permission-revocation errors.
- Avoid replaying a consumed share on activity recreation.
- Stop stripping valid trailing punctuation from shared URLs.
- Update privacy documentation; bump only the phone to version 0.5.1/code 5. Existing notes and the Supernote/Obsidian packages are unchanged.

## Verification and scope

Reviewed the authored phone Java, Supernote TypeScript/Kotlin, protocol and placement tests, upstream external-link patches, manifests/configuration, signing/build scripts, and published compatibility installers. This is not a line-by-line audit of React Native, the Supernote SDK, or all upstream Obsidian functionality.

- Phone debug build and Android lint succeed (lint has warnings, no errors).
- 34 deterministic phone tests pass. The opt-in live Java metadata smoke test resolved the supplied Substack redirect to **Insects Matter More Than People** in debug and release runs. One intervening live probe returned the empty fallback rather than metadata; a subsequent probe passed. External sites can fail or deny requests, so fetching is deliberately best-effort, not a guaranteed title service. Normal release builds skip this network-dependent test.
- Supernote's 13 tests, TypeScript check, and ESLint pass.
- All 222 tests in the local Obsidian working copy pass (see the source/version caveat above).
- The `open.substack.com/pub/.../p/...` form also resolves correctly using the HttpURLConnection client used on Android (302 → 200; title present). Final release lint passes with warnings and no errors.
- A signed, unpublished `releases/0.5.1/LinkBridgePhone-0.5.1.apk` was built and verified against the existing release certificate. The jsoup license is present in APK assets. See the candidate release notes for the checksum and physical-test checklist.
- Failure injection confirms the receipt-gap duplicate described above.
- No USB devices were attached. Real phone → Nomad regression testing, radio adversarial tests, and physical title layout verification remain outstanding. No claims here imply those tests were run.

Metadata parser documentation: [jsoup download/Android support](https://jsoup.org/download), [connection limits](https://jsoup.org/apidocs/org/jsoup/Connection).

## 0.6.0 implementation addendum

1. Saves now require an explicit `true`, followed by saved-link readback before ACK.
2. Durable pre-insertion journal plus original-page link-ID reconciliation closes
   the receipt gap; ambiguous outcomes stop instead of guessing. Failure tests
   cover save false, receipt failure, crash before/after insertion, lost ACK, and
   pre-existing same-URL links.
3. Receiver state is main-looper confined and owned by one session. Every event
   validates session and GATT identity; close settles outstanding receive/ACK
   promises. Four native regression tests pass, including timeout/retry/late events.
4. Shared protocol v2 adds 128-bit secret onboarding, Keystore-wrapped pairing,
   one-use HMAC authentication, HKDF session keys, and AES-GCM records. Wrong key,
   replay, tampering, purpose separation, and frame bounds are tested. No plaintext
   fallback. This is not an independent cryptographic audit; see SECURE-PROTOCOL.md.
5. At capacity, new items are refused visibly. Existing-ID updates remain allowed;
   empty-string preferences are mutable. No silent oldest-item eviction remains.
6. Maintained rev2 restore scripts validate all binary sources and preserve live
   `data.json`. PowerShell and POSIX regression tests pass. Historical 0.5.0 assets
   remain unmodified snapshots; the next bundle uses the corrected scripts.
7. Packaging now fails on native/bundle/validation errors, selects the explicit
   fresh debug-custom APK, checks native class descriptors and archive contents,
   stages in a new directory, and refuses to overwrite an existing artifact.
   Failure-injection tests pass.

The phone automatically composes `Author, Article title` on new shares, including
shares that already supply a useful title. Meta-author and article JSON-LD are
supported, author profile URLs are ignored, and publisher names are not substituted.
The supplied Substack URL passed a live Java/HttpURLConnection check returning
`Bentham's Bulldog, Insects Matter More Than People` with the original URL retained.
Online lookup remains optional and best-effort.

Native Android text measurement replaces the old heuristic. Display text can be
shortened; the full bounded label and exact URL are retained. Actual Supernote
font metrics/placement and stable element UUID behavior still need device checks.

CI now defines phone tests/lint, Supernote JS/types/lint/native tests, packaging
failure checks, cross-platform restore checks, and a pinned compatibility rebuild.
Local gates were exercised; hosted CI has not run because nothing was pushed.
The compatibility build now packages exact modified sources, runtime dependency
sources/notices, licenses, and hashes. Its verified parser package version is
**0.5.4 at b95d1fd**, not the old documentation's 0.7.1 label.
