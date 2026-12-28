# Public beta release checklist

## 0.8.1, not yet published

Built for current firmware (Chauvet 3.30.45 or newer, `sn-plugin-lib` 0.2.5). Automated
tests cover the changes. None of this has run on a device yet:

- [ ] Update the Nomad's firmware, then install both 0.8.1 apps as upgrades.
- [ ] The Inkhop button appears, and the plugin still has its pairing or accepts a new code.
- [ ] Both file requests appear once; refusing one gives a clear message and Retry asks again.
- [ ] Bluetooth receives a link from the phone.
- [ ] On a handwritten page the link lands in clear space, not on writing. The
  `InkhopTiming` log line says `"quickBottoms":"agree"`.
- [ ] Three queued links arrive in the order they were shared.
- [ ] A full page is refused, and the same link is then added to another page.
- [ ] An edited label arrives once, with the new text.
- [ ] A link containing `|` or `{}` arrives, and opens from the note.

## 0.8.0

The **0.8.0 public beta** was published on 2026-12-05 with the owner's explicit
authorization. Its additional checks stand as follows. The unchecked ones were not
done before publication; the 0.8.0 release notes say so, and they remain open:

- [x] Author/title lookup, delivery journal, session isolation, outbox capacity,
  settings-preserving restore, and fail-closed packaging implemented and tested.
- [x] Pairing/encrypted protocol implemented; automated forged-read/ACK, wrong-key,
  tamper/replay, and stale-callback tests pass.
- [x] Pinned compatibility rebuild includes licenses, source, and provenance.
- [x] Install both candidate apps and verify one-time Keystore-backed pairing. The
  Supernote plugin upgrades in place; the phone app is a fresh install under the
  Inkhop application ID and needs a new pairing code.
- [x] Queue three links and verify one opening of the Supernote plugin saves all of them.
- [ ] Share the supplied Substack article on cellular, receive with Supernote
  Wi-Fi off, inspect the author/title, reposition, sync, and click it in Obsidian.
- [ ] Test Unicode/long labels, dense-page placement, and stable saved link UUIDs.
- [ ] Interrupt receive/save/ACK, restart, and verify journal recovery without duplicates.
- [ ] Use a separate untrusted BLE peer and verify no URL disclosure/insertion/ACK.
- [ ] Complete independent secure-protocol review before claiming stable security.
- [x] Run hosted CI, verify final checksums, and explicitly authorize publication.

## Required before posting

- [x] Select `adiuv0/Inkhop` as the repository target and the MIT License.
- [x] Generate one long-lived Android release-signing keystore outside the repository.
- [x] Store its plaintext recovery credentials in a separate password manager or encrypted backup.
- [x] Build the phone APK with `apps/phone/Build-SignedRelease.ps1`; never distribute the debug APK.
- [x] Build the `.snplg` from a clean dependency install and confirm sensitive SDK parameter logging is absent from the bundle.
- [x] Re-run the dated dependency audit in `docs/DEPENDENCY-SECURITY.md`; the remaining no-fix `image-size` build-time exception is documented there.
- [x] Verify the signed phone APK and exact public `.snplg` artifact on the physically tested phone and Nomad, including a save-confirmed BLE round trip.
- [x] Verify one Partner-app-synchronized `.note` fixture in the packaged Obsidian compatibility build.
- [x] Generate SHA-256 checksums for every release asset.
- [x] State clearly which Supernote firmware is required.
- [x] State the physically verified device/firmware matrix and label every other device unverified.
- [x] Include the Obsidian backup/restore compatibility bundle until the upstream changes ship.

## Upstream work

- [x] Rebase external-target parsing onto the current `supernote-typescript` source.
- [x] Add a real Nomad external-URL fixture and exact-target regression test.
- [x] Rebase external anchor handling onto the current Supernote Obsidian viewer.
- [x] Pass current upstream builds, lint, and test suites in fresh checkouts.
- [x] Prepare final apply-checked diffs and proposed PR text for project-owner review.
- [ ] Open the parser PR first.
- [ ] After parser acceptance, update the Obsidian submodule and open the viewer PR.

## Required before a stable 1.0

- [ ] Physically validate and independently review the 0.6.0 authenticated/encrypted sessions.
- [ ] Chunked transport for URLs longer than the BLE attribute limit.
- [ ] Physical verification on additional Supernote and Android models.
- [ ] A documented support and upgrade policy.
