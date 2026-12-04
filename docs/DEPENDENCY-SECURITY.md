# Dependency security notes

Last reviewed: 2026-09-21.

The Supernote plugin must currently remain on the React Native generation supported by Supernote's preview plugin SDK. The repository nevertheless pins compatible patched build tooling where possible:

- React Native Community CLI 18.0.1 fixes the Metro development-server command-injection issue affecting 18.0.0.
- `fast-xml-parser` is overridden to 5.10.1 to remove the currently reported XML parser/builder advisories in the CLI's Android configuration path.
- The 0.6.0 candidate updates compatible `js-yaml` locks and overrides `qs` to
  6.16.0 in build/server tooling. These do not change the Supernote host's React
  Native runtime version.

`npm audit --omit=dev` still reports two high-severity `image-size` denial-of-service advisories through Metro. As of this review there is no published patched `image-size` release. LinkBridge reaches it only during local Metro asset bundling, where inputs are repository-controlled app assets; it is not included as an active URL/image parser in the installed LinkBridge plugin runtime. Do not run the Metro development server on an untrusted network, and re-check for a patched release before each public build.

This is a narrow, dated exception rather than a blanket acceptance of audit failures. A stable release should move to a Supernote-supported SDK stack in which the remaining advisories are resolved.

The new pinned Obsidian compatibility build updates runtime `colord` and `fflate`
locks and passes `npm audit --omit=dev` for both viewer and parser (zero advisories
reported at this check). Build/dev dependency advisories remain in the upstream
toolchain; do not expose development servers to untrusted networks. Audit results
are time-dependent, not a guarantee that a package is vulnerability-free. The
build script fails on a newly reported runtime advisory before producing an asset.
