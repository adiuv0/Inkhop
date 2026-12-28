# Installing the Inkhop public beta

This guide is for Inkhop 0.8.1. It differs from 0.5.0: **0.6.0 and later
require updating both the phone and Supernote**, followed by one-time code pairing.
Do not mix it with a 0.5.x peer.

Inkhop has three parts: the Android phone app, the Supernote plugin, and a companion plugin for the Supernote Obsidian plugin.

## Requirements

- An Android phone with Bluetooth Low Energy peripheral advertising support. Android 8 or later is required.
- A Supernote Nomad or Manta on Chauvet 3.30.45 or newer, with a visible **Settings → Apps → Plugins** page. 0.8.1 is built for 3.32.46, so prefer that or a later version.
- The `philips/supernote-obsidian-plugin` community plugin if you want clickable links on the computer.

### Which Inkhop for which firmware

Plugins used to need a separate preview firmware. They are part of the regular firmware
now; the [Supernote changelog](https://support.supernote.com/change-log/changelog-for-manta-and-nomad) lists the
versions. Supernote changed the plugin system on the way, so the plugin has to match:

| Supernote firmware | Inkhop plugin |
| --- | --- |
| Chauvet 3.30.45 or newer | 0.8.1 |
| Plugin-preview firmware from spring 2026 (such as `Chauvet.E103.2605211001.2352_beta`) | 0.8.0 |

A plugin on the wrong side of this change is not expected to load. If you are coming from the preview firmware,
sync or back up your notes, update the firmware first, and then install the new plugin.
Go straight to 3.32.46 or newer, because it fixes installed plugins disappearing after a system
update. Treat the update as one-way: Supernote warns against going back to older firmware
yourself.
The phone app works with either plugin.

### What has been tested on devices

0.8.0 was used on a Supernote Nomad with the preview firmware above and a Pixel 11 Pro
Fold on Android 17, with the phone on cellular data and no Wi-Fi on the Nomad. **0.8.1
has not been used on a device yet.** Manta, A5 X, A6 X, Samsung phones, and other Android devices may work but have not yet been physically verified. iPhone is not supported.

## 1. Phone

Install `InkhopPhone-<version>.apk` on the Android phone. Android may ask you to
allow installation from the app that opened the APK. Inkhop requests Nearby
Devices/Bluetooth access. Since 0.6.0 it also has internet permission for optional
author/title lookup; turn that off in the app if desired. Version 0.5.0 did not
have internet permission.

Inkhop installs as a new app next to an earlier LinkBridge build, because the rename
changed the Android application ID. Links still waiting in the LinkBridge outbox and
its pairing code are not carried over: send or note those links first, pair Inkhop
once as described below, then uninstall LinkBridge so the two do not advertise at
the same time. Later Inkhop versions install as ordinary upgrades and keep the outbox.

## 2. Supernote

1. Copy `InkhopSupernote-<version>.snplg` into the Supernote `MyStyle` folder using USB or the Supernote Partner app.
2. On the Supernote, open **Settings → Apps → Plugins → Add Plugin**.
3. Choose the Inkhop package and install it.

The first time you open Inkhop, the Supernote asks whether it may read and change files.
It needs both to find a clear spot on the open page and to save the link there. Choose
the option that always allows it, or the question returns.

Installing a newer Inkhop package upgrades the existing plugin when its version code is higher.

A Supernote that already runs LinkBridge 0.6.0 upgrades in place and keeps its
saved delivery receipts.

Then pair once: tap **Pair a Supernote / show code** on the phone. Open Inkhop on
the Supernote and enter the displayed 32-character code (hyphens/spaces optional);
if the Supernote was paired with an earlier app, use **Change paired phone** there.
Keep the code private. Subsequent shares require no code entry. **Replace code**
on the phone revokes the previous pairing; enter the replacement on the Supernote.
Only devices with that code can decrypt links and acknowledge delivery.

## 3. Obsidian

Install and enable the normal [Supernote Obsidian plugin](https://github.com/philips/supernote-obsidian-plugin) from Obsidian's community plugins, then add the Inkhop companion plugin next to it. The companion leaves the Supernote plugin untouched, so community-plugin updates keep working.

1. Build it from `apps/obsidian-companion` (`npm ci && npm run build`), or download `main.js` and `manifest.json` from a release.
2. Copy both files into `<vault>/.obsidian/plugins/inkhop/`.
3. In Obsidian, open **Settings → Community plugins** and enable **Inkhop**.

Clicking an Inkhop link in the Supernote viewer then opens it in your browser, and the Supernote plugin's markdown export lists each page's web links.

If you used a `LinkBridge-Obsidian-Compatibility` bundle, run its restore tool (or reinstall the Supernote plugin from Community plugins) before enabling the companion. Close Obsidian first. The restore in the **3.1.2-rev2** bundle (`tools/obsidian-compatibility`) changes only the three code files and preserves current settings; the older 0.5.0 bundle's restore also overwrites `data.json`, so prefer the corrected script.

## Everyday use

1. Share a web page from Android to **Inkhop**.
2. Open the destination note and page on the Supernote.
3. Open **Plugins → Inkhop**. It receives every link waiting on the phone, in the order you shared them.
4. After the link is saved, move the already-selected title with the lasso if desired.

To change a label, edit it in the phone app and tap **Send to Supernote**. This renames the
waiting link. **Discard this link** removes the link shown in the fields.

If a page has no room, turn to another page and open Inkhop again. If Inkhop was
interrupted while inserting, it names the note and page to reopen. **Add to this page
instead** is for when that page is gone or the link is not on it.

No shared Wi-Fi, server, account, or internet connection on the Supernote is involved.
