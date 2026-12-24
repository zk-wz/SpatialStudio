# Client version manifests

- Each filename identifies one App Center client version and must match `clientVersion`.
- Specify `appId`, `recipe` and installable package `version` for every app. Set `recipeVersion` when the source version differs from the package version.
- Keep display rules and package versions per entry in the manifest. Do not maintain a global entry list.
- For command-line candidates outside current official distribution that must stay hidden from the app list, set `manualOnly: true` on the hidden entry. Never use it on visible entries. It does not add packages to release bundles.
- Client generation and service publication must use the same manifest. Tools reject version mismatches, duplicate entries and mixed versions within a suite.
- Keep declarations only, not downloads, source, artifacts or local configuration.
- `../defaults.json` only selects the current APK's default client manifest. Package the base after actual local installation. Automatically reuse or download default app bundles; no frozen directory or historical snapshot is required. Maintain real entries and supply on manifest updates. Builds do not compare original developer-machine digests.
- `initialApps` lists selected `appId` values to install by default during environment preparation. Builds use local cache or public bundles. Packages can be upgraded and uninstalled by actual package identity.
- Declare inclusion, versions, preinstallation, recommendation order, entry visibility and review status here. Put names, icons, translations, default MIME associations, opening from App Center and launch configuration in app recipes per [app attributes](../APP-ATTRIBUTES.md).
