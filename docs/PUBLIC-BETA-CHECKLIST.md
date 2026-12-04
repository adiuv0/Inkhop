# Public beta release checklist

The checked items below record the **historical 0.5.0 release**, not approval to
publish the current working tree. The current candidate (the 0.6.0 work, receiving
every waiting link, and the Inkhop rename, versioned 0.7.0) additionally requires:

- [x] Author/title lookup, delivery journal, session isolation, outbox capacity,
  settings-preserving restore, and fail-closed packaging implemented and tested.
- [x] Pairing/encrypted protocol implemented; automated forged-read/ACK, wrong-key,
  tamper/replay, and stale-callback tests pass.
- [x] Pinned compatibility rebuild includes licenses, source, and provenance.
- [ ] Install both candidate apps and verify one-time Keystore-backed pairing. The
  Supernote plugin upgrades in place; the phone app is a fresh install under the
  Inkhop application ID and needs a new pairing code.
- [ ] Queue three links and verify one opening of the Supernote plugin saves all of them.
- [ ] Share the supplied Substack article on cellular, receive with Supernote
  Wi-Fi off, inspect the author/title, reposition, sync, and click it in Obsidian.
- [ ] Test Unicode/long labels, dense-page placement, and stable saved link UUIDs.
- [ ] Interrupt receive/save/ACK, restart, and verify journal recovery without duplicates.
- [ ] Use a separate untrusted BLE peer and verify no URL disclosure/insertion/ACK.
- [ ] Complete independent secure-protocol review before claiming stable security.
- [ ] Run hosted CI, verify final checksums, and explicitly authorize publication.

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
- [x] State clearly that Supernote plugin-preview firmware is currently required.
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
