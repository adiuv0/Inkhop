# LinkBridge compatibility for Supernote (Unofficial) 3.1.2

This is a patched community plugin, not an official Obsidian or Ratta release.
Close Obsidian before installing or restoring. Install the community Supernote
plugin first. Run `Install-LinkBridgeObsidian.ps1 -VaultPath "your vault"` on
Windows, or `sh install-linkbridge-obsidian.sh "your vault"` on macOS/Linux.

Only `main.js`, `manifest.json`, and `styles.css` are replaced. Installation
backs up the previous directory under `.obsidian/linkbridge-backups/`.
To undo the code change, run the corresponding `Restore-PreviousObsidianPlugin.ps1`
or `restore-previous-obsidian-plugin.sh` with the same vault path. Restore validates
all three source files before copying and **preserves your current settings**.
If you intentionally need old settings, separately back up the current `data.json`
before manually copying that one file from your chosen backup. This is not done
automatically. A disk error during copying can still require rerunning restore.

## License and source

LinkBridge-authored changes are MIT. The upstream viewer is MIT and the parser
is **GPL-3.0-or-later**. The combined redistributed JavaScript bundle is provided
under GPL-3.0-or-later; it is not a wholly MIT bundle. Preserve the included
licenses and notices when redistributing. See `THIRD-PARTY-NOTICES.md`,
`licenses/`, and `BUILD-PROVENANCE.json`.

`corresponding-source.zip` contains the exact patched viewer and parser source,
their lockfiles/build instructions, and installed runtime dependency source and
license files used for the build. Extract it, read `BUILD-SOURCE.md`, and rebuild
with Node/npm. Source accompanies the binary instead of relying on an expiring
download or an offer to provide it later. Installation does not copy the source
archive into your vault.
