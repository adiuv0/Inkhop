# Dependency security notes

Last reviewed: 2026-12-28.

The Supernote plugin must currently remain on the React Native generation supported by Supernote's plugin SDK (`sn-plugin-lib` 0.2.5 uses 0.79.2). The repository nevertheless pins compatible patched build tooling where possible:

- React Native Community CLI 18.0.1 fixes the Metro development-server command-injection issue affecting 18.0.0.
- `fast-xml-parser` is overridden to 5.12.1 to remove the currently reported XML parser/builder advisories in the CLI's Android configuration path.
- `qs` is overridden to 6.16.2 in build/server tooling. These overrides do not change the Supernote host's React Native runtime version.

`npm audit fix` (without `--force`) was applied again on 2026-12-04, after the 0.6.0 candidate and the 0.5.1 review fixes were merged, and both overrides were raised to their patched releases. It was applied once more on 2026-12-28, which moved `semver` to 6.3.2 and 7.8.6 for an advisory published since. `npm audit --omit=dev` now reports only:

- `image-size` denial-of-service advisories through Metro. Fixed releases exist only in the 2.x line, while Metro 0.82 requires `image-size@^1`. Inkhop reaches it only during local Metro asset bundling of repository-controlled assets; it is not part of the installed plugin runtime.

The full `npm audit`, which includes development tooling, also reports moderate `minimatch` advisories through the `@typescript-eslint` packages that the React Native lint preset pulls in. They affect linting only, and npm cannot resolve them without a breaking (`--force`) upgrade.

Do not run the Metro development server on an untrusted network, and re-check before each public build.

This is a narrow, dated exception rather than a blanket acceptance of audit failures. A stable release should move to a Supernote-supported SDK stack in which the remaining advisories are resolved.

The new pinned Obsidian compatibility build updates runtime `colord` and `fflate`
locks and passes `npm audit --omit=dev` for both viewer and parser (zero advisories
reported at this check). Build/dev dependency advisories remain in the upstream
toolchain; do not expose development servers to untrusted networks. Audit results
are time-dependent, not a guarantee that a package is vulnerability-free. The
build script fails on a newly reported runtime advisory before producing an asset.
