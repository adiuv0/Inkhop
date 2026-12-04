# Installing the LinkBridge public beta

The public 0.5.0 release and local 0.6.0 candidate differ. **0.6.0 requires updating
both the phone and Supernote**, followed by one-time code pairing. It is not yet
physically validated or published; do not mix it with a 0.5.x peer.

LinkBridge has three parts: the Android phone app, the Supernote plugin, and external-link compatibility for the Supernote Obsidian plugin.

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

Install `LinkBridgePhone-<version>.apk` on the Android phone. Android may ask you to
allow installation from the app that opened the APK. LinkBridge requests Nearby
Devices/Bluetooth access. Version 0.6.0 also has internet permission for optional
author/title lookup; turn that off in the app if desired. Version 0.5.0 did not
have internet permission. Install as an upgrade without uninstalling to retain
your outbox.

## 2. Supernote

1. Copy `LinkBridgeSupernote-<version>.snplg` into the Supernote `MyStyle` folder using USB or the Supernote Partner app.
2. On the Supernote, open **Settings → Apps → Plugins → Add Plugin**.
3. Choose the LinkBridge package and install it.

Installing a newer LinkBridge package upgrades the existing plugin when its version code is higher.

For 0.6.0, tap **Pair a Supernote / show code** on the phone. Open LinkBridge on
the Supernote and enter the displayed 32-character code (hyphens/spaces optional).
Keep the code private. Subsequent shares require no code entry. **Replace code**
on the phone revokes the previous pairing; enter the replacement on the Supernote.
Only devices with that code can decrypt links and acknowledge delivery.

## 3. Obsidian compatibility

Install and enable the normal [Supernote Obsidian plugin](https://github.com/philips/supernote-obsidian-plugin) first. Until external URL handling is accepted upstream, use the `LinkBridge-Obsidian-Compatibility-<version>.zip` release asset.

The compatibility installer backs up the existing plugin before replacing its three
distributable files. It does not alter `.note` files, vault content, or `data.json`.
In **3.1.2-rev2**, restore changes only the three code files and preserves current
settings. The older 0.5.0 bundle's restore also overwrites settings; use the corrected
script instead. Close Obsidian before installing/restoring. The rev2 ZIP includes
licenses, exact source, and build provenance; the original public ZIP did not.

## Everyday use

1. Share a web page from Android to **LinkBridge**.
2. Open the destination note and page on the Supernote.
3. Open **Plugins → LinkBridge**.
4. After the link is saved, move the already-selected title with the lasso if desired.

No shared Wi-Fi, server, account, or internet connection on the Supernote is involved.
