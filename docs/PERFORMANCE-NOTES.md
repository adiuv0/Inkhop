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

## Two measured receives with 0.7.2 (phone and plugin)

Both are single links received on 2026-12-05, each on a different page. Three
queued links have not been timed yet, so the kept connection is still unmeasured
on the devices.

An empty page:

```json
{"link":1,"receiveMs":3799,"bluetooth":{"received":3772,"authenticated":3635,"mtu":3505,"found":124,"services":3547,"connected":628},"deliverMs":508,"ackMs":33,"readPageMs":44,"elements":0,"prefetchMs":97,"checkMs":14,"baseline":"kept","placement":"below","insertMs":102,"saveMs":202,"confirmMs":49,"confirm":"element"}
```

A page with 377 elements, written to the bottom:

```json
{"link":1,"receiveMs":4562,"bluetooth":{"received":4546,"authenticated":4440,"mtu":4328,"found":46,"services":4367,"connected":1271},"deliverMs":1132,"ackMs":50,"readPageMs":1710,"elements":377,"prefetchMs":1741,"warmUpMs":1001,"checkMs":285,"baseline":"kept","placement":"gap","placementMs":60,"insertMs":125,"saveMs":246,"confirmMs":245,"confirm":"element"}
```

| | Empty page | 377 elements, full |
| --- | --- | --- |
| Bluetooth until the link is received | 3.8 s | 4.6 s |
| of which connected until the MTU answer | 2.9 s | 3.1 s |
| Page read during the Bluetooth wait | 0.1 s | 1.7 s |
| Gap warm-up during the Bluetooth wait | none needed | 1.0 s |
| Page work after the link arrives | 0.5 s | 1.1 s |
| Total | 4.3 s | 5.7 s |

What the two runs show:

- The early page read and the gap warm-up both finished inside the Bluetooth wait.
  On the full page the gap search then took 60 ms, against 4.2 s in the 0.7.1 run.
- The cheap readback and the "page unchanged" check worked on the device in both
  runs (`confirm: element`, `baseline: kept`).
- Bluetooth is now about four fifths of a receive, and the automatic discovery of
  the phone's attribute database is about 3 seconds of it. On the full page the
  connection itself also took 1.2 s.
- The 0.7.1 run above was on a denser page (618 elements), so the totals are not a
  like-for-like comparison. Its page read was 2.7 s, which would still fit inside
  the Bluetooth wait.

## Measured receives with 0.8.0 (direct L2CAP channel)

Recorded on 2026-12-05 with phone and plugin 0.8.0. The channel opened on the Nomad
every time, and no receive fell back to GATT.

A single link on a page with one element:

```json
{"link":1,"receiveMs":1556,"bluetooth":{"received":1534,"authenticated":1391,"connected":1291,"l2cap":349,"found":340},"deliverMs":532,"ackMs":99,"readPageMs":57,"elements":1,"prefetchMs":109,"warmUpMs":24,"checkMs":17,"baseline":"kept","placement":"gap","placementMs":1,"insertMs":96,"saveMs":177,"confirmMs":63,"confirm":"element"}
```

Three queued links, received in one opening on a page with 275 elements that was
written to the bottom:

```json
{"link":1,"receiveMs":1094,"bluetooth":{"received":1068,"authenticated":1065,"connected":966,"l2cap":150,"found":145},"deliverMs":1845,"ackMs":89,"readPageMs":1262,"elements":275,"prefetchMs":1310,"warmUpMs":720,"checkMs":552,"baseline":"kept","placement":"gap","placementMs":41,"insertMs":110,"saveMs":228,"confirmMs":208,"confirm":"element"}
{"link":2,"receiveMs":145,"bluetooth":{"received":142,"l2cap":0,"authenticated":94,"reused":0},"deliverMs":831,"ackMs":138,"checkMs":22,"baseline":"kept","placement":"gap","placementMs":41,"insertMs":116,"saveMs":237,"confirmMs":162,"confirm":"element"}
{"link":3,"receiveMs":221,"bluetooth":{"received":218,"l2cap":0,"authenticated":121,"reused":0},"deliverMs":824,"ackMs":56,"checkMs":15,"baseline":"kept","placement":"gap","placementMs":52,"insertMs":116,"saveMs":245,"confirmMs":229,"confirm":"element"}
```

| | One element | 275 elements, first link | second link | third link |
| --- | --- | --- | --- | --- |
| Bluetooth until the link is received | 1.6 s | 1.1 s | 0.15 s | 0.22 s |
| of which opening the channel | 0.94 s | 0.82 s | kept open | kept open |
| Page work after the link arrives | 0.5 s | 1.8 s | 0.8 s | 0.8 s |
| Total | 2.1 s | 2.9 s | 1.0 s | 1.0 s |

What the runs show:

- Receiving a link over the channel took 1.1 to 1.6 s, against 3.8 to 4.6 s over
  GATT with 0.7.2. Opening the channel is most of that. The handshake and the three
  records took 0.1 to 0.25 s.
- The kept connection works on the devices, on the channel: the second and third
  links arrived 0.15 and 0.22 s after they were asked for, and the three links were
  saved in about five seconds in total.
- The page is the limit again on a dense page. Bluetooth finished after 1.1 s, but
  the early page read (1.3 s) and the gap warm-up (0.7 s) were still running, so
  delivery of the first link waited for them. That is the 1.8 s.
- Each further link costs about 0.8 s of page work: a save (0.24 s), the readback
  (0.2 s), the insertion (0.12 s) and the confirmation.
## What is still slow, largest first

Status after 0.8.0: the direct channel in item 2 is built and measured above, and it
removed the discovery. Items 1 and 3 run during the Bluetooth wait since 0.7.2, but
that wait is now shorter than the page read on a dense page, so the full page read
(item 3) is the largest remaining cost for the first link.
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
