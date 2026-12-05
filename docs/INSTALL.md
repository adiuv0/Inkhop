# Installing the Inkhop public beta

The public 0.5.0 release and the current candidate differ. **0.6.0 and later require
updating both the phone and Supernote**, followed by one-time code pairing. The
candidate (0.8.0) has been used on a Pixel 11 Pro Fold and a Nomad, but it is not
published and its release checks are still open. Do not mix it with a 0.5.x peer.

Inkhop has three parts: the Android phone app, the Supernote plugin, and a companion plugin for the Supernote Obsidian plugin.

## Requirements

- An Android phone with Bluetooth Low Energy peripheral advertising support. Android 8 or later is required.
- A Supernote with the plugin-preview firmware and a visible **Settings → Apps → Plugins** page.
- The `philips/supernote-obsidian-plugin` community plugin if you want clickable links on the computer.

Supernote plugin support is still a preview feature as of August 2026. Stable and ordinary public-beta firmware may not include the Plugins page. The current [Supernote developer preview announcement](https://www.reddit.com/r/Supernote_dev/comments/1u842pk/plugin_preview_build_chauvet32942_beta_for_manta/) explains that distinction and provides the current firmware path. Do not change firmware casually if your notes depend on beta-only behavior.

Physical verification currently covers:

- Supernote Nomad on plugin-preview firmware (`Chauvet.E103.2605211001.2352_beta` build identifier).
- Pixel 11 Pro Fold on Android 17.
- Phone on cellular data while the Nomad has no Wi-Fi connection.

Manta, A5 X, A6 X, Samsung phones, and other Android devices may work but have not yet been physically verified. iPhone is not supported.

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
3. Open **Plugins → Inkhop**. It receives every link waiting on the phone.
4. After the link is saved, move the already-selected title with the lasso if desired.

No shared Wi-Fi, server, account, or internet connection on the Supernote is involved.
