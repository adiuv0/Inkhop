# Inkhop 0.7.0 — unpublished merge candidate

Built locally on 2026-12-04. Not published, and not yet tested on devices.

## What this is

Two lines of work grew separately from the 0.5.0 public beta, and this candidate
merges them:

- **LinkBridge 0.6.0**, which was installed on the Pixel and Nomad on 2026-09-23 but
  never committed or pushed: online author/title lookup, one-time pairing with an
  encrypted protocol v2, the delivery journal with save readback, native label
  measurement, fail-closed packaging, and the rev2 Obsidian compatibility tooling.
  See [its notes](../0.6.0/README.md) and the
  [code review](../../docs/CODE-REVIEW-2026-09-21.md).
- **The GitHub pull requests** built on 0.5.0 without that work: the review fixes
  labelled 0.5.1, the Obsidian companion plugin, and the rename to Inkhop.

The 0.6.0 code is the base for the phone app and the Supernote plugin, because it is
the newer design and the one that ran on the devices. On top of it this candidate
keeps, from the GitHub line:

- the Inkhop names, application ID (`com.emilianozazueta.inkhop`) and plugin key
  (`InkhopSupernote`);
- the Obsidian companion plugin, which replaces the patched compatibility bundle;
- receiving every waiting link in one opening of the Supernote plugin (up to 25).
  This was reimplemented for protocol v2: the encrypted metadata record gains an
  optional `remaining` count, the phone starts sending the next link as soon as a
  save is confirmed, and the plugin opens a new secure session per link;
- handling a share once, including when the app is relaunched from Recents, staying
  alive across folds and rotations, and resuming an in-progress send after the
  activity is recreated;
- answering a read when nothing is being sent, so the Supernote fails fast.

Not carried over, because protocol v2 supersedes them:

- "only the device that read the URL may confirm it". Confirmations are now
  authenticated and encrypted with the pairing secret.
- the `urlBytes` field and the deferred MTU request. The v2 handshake needs a larger
  MTU for its first write, so the receiver always negotiates one, and a truncated
  record fails authentication.

## Compatibility

- Protocol v2 is unchanged on the wire. A 0.7.0 phone and a LinkBridge 0.6.0 plugin,
  or the reverse, still exchange links one at a time; the extra `remaining` field is
  ignored by 0.6.0 and treated as zero when missing. 0.5.x peers remain incompatible.
- The Supernote plugin keeps its plugin ID and upgrades in place (version code 16).
  Saved delivery receipts and the stored pairing code stay on the device.
- The phone app has a new application ID, so it installs next to LinkBridge instead
  of upgrading it. It creates its own pairing code: enter it on the Supernote with
  **Change paired phone**, then uninstall LinkBridge. Links still queued in the old
  app are not migrated.

## Verification

- Phone: 58 unit tests (57 pass, the network-dependent one is skipped by default),
  release lint with no errors, and a signed APK verified against the existing
  release identity.
- Supernote: 26 Jest tests, TypeScript, ESLint and 4 native session tests pass. The
  package was built with `npm run build:plugin` and validated for bundle, config
  and native classes.
- Obsidian companion: 10 Vitest tests and the production build pass.
- `npm audit --omit=dev` for the Supernote plugin reports only the documented
  `image-size` build-time exception.
- Hosted CI has not run on this merge yet.

Fixed while building: the plugin packager wrote backslash entry names when run from
Windows PowerShell 5.1 (which `npm run build:plugin` uses), so the plugin icon was
stored under the wrong name. It now writes forward slashes and checks for them.

## Device checks before publishing

Everything listed as outstanding for 0.6.0 still applies. In addition:

1. Install the plugin as an upgrade and the phone app as a new app, then pair with
   **Change paired phone**.
2. Share one article and confirm the author/title label, the save, and the phone's
   outbox clearing.
3. Queue three links, open the plugin once, and confirm all three are saved without
   duplicates and that the lasso selection of an earlier link does not disturb the
   next insertion.
4. Fold or rotate the phone during a send and relaunch the app from Recents; the
   link must not be queued twice.
