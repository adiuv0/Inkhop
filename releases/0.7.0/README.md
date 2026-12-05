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

## Supernote plugin 0.7.1: faster saves

Only the plugin changed; the phone app stays at 0.7.0 and the protocol is the same.

On a page with about 620 handwriting strokes, one read of all page elements took
about three seconds on the Nomad, and 0.7.0 did four of them per link. On a page
written to the bottom it also read the points of every stroke to look for free space.

- The page is read in full once per opening and kept current as links are added,
  instead of four times per link.
- After inserting, the note is saved once and only the newly added element is read
  back, using the page's element numbers. If the page did not grow by exactly that
  one link, the whole page is read again as before.
- A second and later link in the same opening reuses the page after a cheap check
  that nothing was added or removed.
- On a full page, free space is searched row by row from the bottom, and exact
  stroke bounds are read only for strokes that can reach the row being tried.
- With several links, only the last one is lasso-selected, after everything is saved.
- Each link logs one `InkhopTiming` line with durations for the Bluetooth phases
  and the page work. It contains no addresses or titles.

Recovery is unchanged: the journal, the save that must succeed, and the readback
from the note file all still gate the confirmation, and an interrupted delivery is
still resolved from a full page read. 42 Jest tests pass, including a simulated
note page for the new page handling. Not yet timed on a device.

## Phone app and plugin 0.7.2: faster receiving

Both apps change. Each still works with the other side's older version.

- **The page is read while Bluetooth connects.** The plugin starts saving and reading
  the destination page as soon as it opens, in parallel with finding and connecting
  to the phone. Before, the two ran one after the other, so on a dense page the
  roughly three-second page read was added to the three to four seconds of Bluetooth.
  When the link arrives, the plugin checks that the page has not changed since the
  early read (a cheap element-number check) and reads it again in full if it has.
- **One connection for all queued links.** After a confirmed save, a 0.7.2 phone keeps
  the Bluetooth connection open, moves to the next waiting link, and serves it to a
  fresh authenticated handshake on the same connection. The plugin keeps the
  connection only when more links are waiting and the phone's encrypted metadata says
  it supports this (`"keep":1`). This skips the 600 ms pause, the scan, the connect,
  the MTU exchange and service discovery for every link after the first. Each link
  still gets its own handshake keys, so one link's keys cannot confirm another.
- **Fallbacks.** If the kept connection drops or fails before a link arrives, the
  plugin disconnects and scans for the phone within the same receive. An older phone
  closes the connection after each link, which triggers exactly this. An older plugin
  disconnects after each link and scans again; the 0.7.2 phone keeps advertising the
  next link for it. If the phone is still preparing the next link (for example
  looking up its title), it refuses the challenge read and the plugin asks again every
  150 ms until the receive times out.
- **The gap search starts early too.** On a page written to the bottom, the plugin
  starts reading exact stroke bounds for the rows the gap search will try first as
  soon as the early page read is done, planning for the narrowest possible link. The
  real search reuses those reads and still makes every placement decision; a stroke
  is never read twice. In the measured run (`docs/PERFORMANCE-NOTES.md`) this search
  took 4.2 s after Bluetooth had finished.
- **Cheaper stroke bounds.** A stroke's bounds were found by converting every pen
  point to page coordinates through the SDK, which validates its arguments on each
  call. The mapping only scales, swaps and mirrors the axes, so the plugin now keeps
  the pen-coordinate extremes and converts two corners. The result is identical,
  which a test checks against converting every point.
- `InkhopTiming` gains `prefetchMs` and `warmUpMs`, and the Bluetooth marks gain
  `reused` or `fallback`.

Unchanged: the journal, the save that must succeed, the readback of the inserted link
and the encrypted, authenticated confirmation still gate every delete on the phone.
Timed on the Pixel and Nomad on 2026-12-05 with single links: 4.3 s on an empty page
and 5.7 s on a full 377-element page. Three queued links are not timed yet.

## Phone app and plugin 0.8.0: a direct Bluetooth channel

With 0.7.2, Bluetooth was about four fifths of a receive, and about three seconds of
it was the Supernote discovering the phone's whole attribute database, which a GATT
connection requires every time (`docs/PERFORMANCE-NOTES.md`).

- **The phone also listens on an LE L2CAP channel** and advertises its channel
  number after the discovery hint. A channel has no attribute database, so there is
  nothing to discover.
- **The plugin uses the channel when the phone offers one.** The handshake, the
  sealed records and the confirmation are the same as over GATT; only the carrier
  differs. The framing is shared code used by both apps
  (`shared/java/com/linkbridge/protocol/StreamFrames.java`).
- **Queued links use the same channel.** The phone sends a new challenge when the
  next link is ready, and each link still gets its own handshake keys.
- **GATT stays as the fallback.** If the channel is not open within three seconds or
  fails before a link has arrived, the plugin connects to the same phone over GATT.
  After two failures in a row it skips the channel for twelve hours.
- `InkhopTiming` marks `l2cap` when the channel is used and `l2capFailed` when it
  fell back.

Compatibility: an older plugin still finds a 0.8.0 phone, because scan filters match
the discovery hint as a prefix, and uses GATT. A 0.8.0 plugin uses GATT with an older
phone. `docs/SECURE-PROTOCOL.md` describes the channel.

Verification: 71 phone tests (one network-dependent test skipped), 50 Jest tests and
11 native tests pass, including the stream exchange, a wrong pairing code, a channel
that will not open and a channel that keeps failing.

Timed on the Pixel and Nomad on 2026-12-05 (`docs/PERFORMANCE-NOTES.md`): the channel
opened every time. A single link took 2.1 s on a nearly empty page. Three queued links
on a full 275-element page took 2.9 s, 1.0 s and 1.0 s, about five seconds in all.
