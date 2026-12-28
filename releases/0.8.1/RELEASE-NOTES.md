# Inkhop 0.8.1 public beta

Not published yet, and not yet used on a device. This page describes what changed and
will list the device checks once they are done.

## Supernote firmware

**0.8.1 needs current Supernote firmware: Chauvet 3.30.45 or newer.** It is built for
3.32.46. Supernote changed its plugin system during 2026, so 0.8.0 is not expected to
load on current firmware, and 0.8.1 is not expected to load on the plugin-preview
firmware from spring 2026. Update the firmware first, then the plugin.

Current firmware asks on first use whether Inkhop may read and change files. It needs
both to find a clear spot on the open page and to save the link there.

## What changed

- **Works with current firmware.** Built with Supernote's newest plugin kit
  (`sn-plugin-lib` 0.2.5), including its new permissions and page coordinates.
- **Links arrive in the order you shared them.** The phone used to send the newest first.
- **A full page no longer traps a link.** When a page had no room, or Inkhop was closed
  while it looked for a spot, the link could only be added to that same page afterwards.
  It can now go to any page. A link that an earlier version tied to a page can be
  released with **Add to this page instead**.
- **Editing a label no longer sends the link twice.** Changing the label of a waiting
  link renames it.
- **Addresses with characters such as `|`, `{`, `}`, `^` or a lone `%` are delivered.**
  The Supernote used to reject them and blame the pairing code. They are passed on
  unchanged. An address that really is incomplete now gets a message that says so.
- When several links are waiting, the phone shows the one you just shared until a
  transfer starts, and then the one being sent. **Discard this link** removes the link
  on screen.

## Upgrading from 0.8.0

Both apps install over 0.8.0 and keep waiting links and saved receipts. The pairing
should carry over as well; if the Supernote asks for a code after the firmware update,
tap **Pair a Supernote / show code** on the phone.

The Obsidian companion is unchanged at 0.1.0.

## What was tested

Automated tests only so far. They cover the changes above on the phone and in the
plugin, but not the firmware's own behaviour: whether the plugin loads, the permission
questions, Bluetooth from the new plugin environment, and where links land on a real
handwritten page. The open device checks are listed in
[docs/PUBLIC-BETA-CHECKLIST.md](../../docs/PUBLIC-BETA-CHECKLIST.md).
