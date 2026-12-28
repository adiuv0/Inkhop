# Inkhop Supernote plugin

This React Native Supernote plugin receives queued URLs from the paired Inkhop Android phone app over an encrypted Bluetooth Low Energy session. For each link it inserts a native external link in the open `.note` page, saves the note, reads the link back, and acknowledges delivery. It keeps going until the phone reports nothing waiting (up to 25 links per opening), then selects the last inserted link and closes.

## Build

Requirements:

- Node.js 18 or newer
- Android SDK with the platform configured by `android/build.gradle`
- 64-bit JDK 17 or newer, selected through `JAVA_HOME`
- Chauvet 3.30.45 or newer for installation and testing (built with `sn-plugin-lib` 0.2.5 for 3.32.46)

From this directory:

```powershell
npm ci
npm run lint
npx tsc --noEmit
npm test -- --runInBand
npm run build:plugin
```

The SDK postinstall patch fixes native-library linkage for plugin packaging and removes a debug statement that would otherwise log link parameters. The build output is `build/outputs/InkhopSupernote-<version>.snplg`. The packager fails instead of producing a package when the native build or bundle is missing or stale, and it refuses to overwrite an existing artifact, so delete or move the previous output first. `JAVA_HOME` must point to the JDK.

The native APK embedded in a plugin build uses the developer machine's ordinary Android debug signing key; no private key is stored in this repository. The `.snplg` is installed and upgraded through Supernote's plugin manager using the version metadata in `PluginConfig.json`.

## Firmware compatibility

The plugin relies on classes that the firmware provides and does not carry them itself. Supernote renamed some of them between `sn-plugin-lib` 0.1.43 and 0.1.65, so a build with the newer SDK does not run on the older preview firmware, and the other way round. Since `sn-plugin-lib` 0.2 the firmware also reports stroke, picture and star coordinates in page pixels instead of digitizer units. Only `maxX` and `maxY` are still digitizer units, and they are deprecated. `elementBounds.ts` holds everything that depends on this. Because a wrong unit would put links on top of handwriting without any error, the plugin measures one stroke exactly on each page and stops using `maxX` there if the two disagree.

## Scope

This component does not request internet access. It needs Bluetooth, which the Supernote plugin environment supplies, and permission to read and write note files. The latter is declared under `uses-permissions` in `PluginConfig.json` and requested on first use; the firmware rejects a request for anything that is not declared there. Pairing codes are wrapped with Android Keystore. See the repository's privacy and security document and `docs/SECURE-PROTOCOL.md` for the protocol and its limits.
