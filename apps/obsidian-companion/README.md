# LinkBridge Web Links (Obsidian companion)

Makes web links that LinkBridge saves in Supernote notes work in [philips/supernote-obsidian-plugin](https://github.com/philips/supernote-obsidian-plugin) without modifying that plugin.

- **Viewer:** clicking a web link in a `.note` (opened directly or embedded) opens it in your browser instead of showing "Linked note not found".
- **Markdown export:** each page's web links are appended to that page's text as a markdown list, with the label shown on the Supernote page and the exact URL.

Links to other notes keep the Supernote plugin's own behavior.

## How it works

Supernote stores a web link's URL, base64-encoded, in the link's `LINKFILE` field, the same field that holds a device path for links to notes. The Supernote plugin's parser turns that value into a note-style name for display but passes the raw field through, so this plugin reads the exact URL from it.

It uses two extension points of the Supernote plugin:

- the `link-click` event its viewer dispatches for links it cannot resolve within the same note, caught here by a capture-phase listener on each Obsidian window before the plugin's own handler runs;
- `registerPageTextProcessor`, the hook it offers companion plugins for adding to the generated markdown. Export processors only run when the export rasterizes pages.

The Supernote plugin documents both as unstable. If a release changes them, web links fall back to the Supernote plugin's normal behavior; nothing in your vault is modified.

Verified against `supernote-obsidian-plugin` 3.1.3/3.1.4-beta.0 and `supernote-typescript` 0.7.3.

## Development

```sh
npm ci
npm test          # unit tests, including the real Nomad fixture in fixtures/supernote
npm run build     # type-checks and writes main.js
```

Install by copying `main.js` and `manifest.json` into `<vault>/.obsidian/plugins/linkbridge-web-links/`.
