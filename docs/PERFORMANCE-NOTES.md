# Receive speed: measurements and open ideas

Working notes from the first timed runs on the Pixel and Nomad (2026-12-04). They
record what was measured, what plugin 0.7.1 changed, and what is still slow, so that
later work starts from numbers instead of guesses.

## One measured receive (plugin 0.7.1, phone 0.7.0)

A single link, received on a handwritten page with 618 elements that was written
to the bottom. This is the `InkhopTiming` line the plugin logged, unedited. It holds
durations and choices only.

```json
{"link":1,"receiveMs":3528,"bluetooth":{"received":3509,"authenticated":3414,"mtu":3312,"found":257,"services":3340,"connected":745},"deliverMs":7954,"ackMs":35,"saveMs":267,"baseline":"page","readPageMs":2745,"elements":618,"placement":"gap","placementMs":4163,"insertMs":143,"confirmMs":403,"confirm":"element"}
```

That is about 11.5 seconds from opening the plugin to the confirmed save: 3.5
seconds of Bluetooth, then 8.0 seconds of page work.

| Step | Time | Notes |
| --- | --- | --- |
| Scan until the phone is found | 0.26 s | Phone was already advertising. |
| Connect | 0.49 s | |
| Connected until the MTU answer | 2.57 s | See below. This is the Bluetooth cost. |
| Service discovery call | 0.03 s | Already cached by then. |
| Handshake and three record reads | 0.17 s | |
| Saves | 0.27 s | Two saves in total. |
| Read every page element | 2.75 s | 618 elements, once per opening. |
| Find a free spot | 4.16 s | Page was full, so the gap search ran. |
| Insert the link | 0.14 s | |
| Read the new link back | 0.40 s | Element-number list plus one element. The cheap path worked. |
| Confirm to the phone | 0.04 s | |

### Why Bluetooth takes 3.5 seconds

The 2.57 seconds between "connected" and the MTU answer is not the MTU exchange.
Android's GATT client discovers the server's whole attribute database on its own
when it connects to a device it has no cache for, and requests from the app wait
behind that. The phone's GATT server holds the services of every app on the phone,
so the database is large. By the time the plugin asks for services they are cached,
which is why that call returns in 28 ms.

So deferring the MTU request, as the 0.5.1 line did, does not help protocol v2. The
cost is the discovery, it is paid on every new connection, and the plugin cannot
skip it through the public GATT API. The phone uses a fresh random address each
time and the devices are not bonded, so nothing is cached between connections.

### Why the page work took 8 seconds

- One read of all elements costs about 3 seconds on this page. Earlier logs showed
  2.2, 2.8 and 3.1 seconds for the same call. 0.7.0 made four of these per link.
- The page was full, so the link could not go under the writing and the gap search
  ran. It reads exact bounds only for strokes near the row it is trying, but each
  stroke costs two bridge calls (size, then points) at an estimated 10 ms each, and this
  page already had several links in its bottom rows, so the search had to climb.

## What plugin 0.7.1 changed

Before 0.7.1, the same page cost four full element reads and three saves per link
(about 13 seconds), and a full page added a read of every stroke's points plus a
candidate search that grew with the cube of the element count. Those figures are
reconstructed from partial logs, because the log daemon prunes the plugin host's
output after the fact. See `releases/0.7.0/README.md` for the list of changes.

## What is still slow, largest first

1. **Gap search on a full page (4.2 s).** Ideas, cheapest first:
   - Warm the exact-bounds cache for the bottom rows while Bluetooth is still
     connecting. The link height is known in advance and the width has a known
     minimum, so the rows that will be tried are predictable. This hides most of
     the cost behind the Bluetooth wait and cannot change the result.
   - Read a stroke's points in one call instead of two. `getRange` passes a start
     and end index to the device; whether an end beyond the last point is tolerated
     is unknown and needs a device check.
   - Keep exact stroke bounds per element ID between openings of the same page.
   - Render the page with `generateNotePng` (transparent background) and look for
     free space in the pixels, in native code. This replaces element geometry for
     placement entirely. Render time, the writable path, and whether templates are
     excluded all need device experiments.
2. **Bluetooth discovery (2.6 s per connection).**
   - Keeping one connection for queued links removes it for links after the first.
   - An LE L2CAP connection-oriented channel (`listenUsingInsecureL2capChannel` on
     the phone, `createInsecureL2capChannel` on the Supernote, Android 10 and
     later) carries the same sealed records without GATT, so there is no attribute
     database to discover. A rough estimate is a little over one second to receive.
     It is a new transport, so it needs a protocol revision with the GATT path kept
     as a fallback, and the Nomad's Android level and controller support must be
     checked on the device first.
   - Swapping roles, with the Supernote advertising and the phone connecting, would
     make the phone discover the Supernote's small database instead. It depends on
     the Nomad supporting advertising.
3. **Full page read (2.7 s).** It is needed for two things: the IDs of links to
   the same address that already exist (the recovery baseline), and the layout.
   Pixel-based placement removes the second need. Removing the first would mean a
   journal baseline built from element numbers, which is weaker if writing is
   erased between an interrupted delivery and its retry. Reading the page while
   Bluetooth connects hides the cost without changing any guarantee.
4. **The status line.** The plugin shows "Receiving link…" for the whole job, so
   page work looks like slow Bluetooth. Showing the current step would at least
   make the wait legible.

## Capturing timings

The log daemon prunes the plugin host's lines within minutes, because the host logs
one line per stroke during a page read. Record live instead:

```sh
adb -s <supernote-serial> logcat -v threadtime -T 1 ReactNativeJS:I '*:S'
```

Each received link produces one `InkhopTiming` line. `bluetooth` holds milliseconds
from the start of the scan to each milestone; the other fields are durations of the
page steps and which path was taken (`baseline`, `placement`, `confirm`).
