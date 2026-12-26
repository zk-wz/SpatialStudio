# Built-in App Center icons

This directory holds built-in icon sources and the shared provenance and license records. The APK mapping covers builtinApps and visibleEntries. Apply the source size requirement below only to these APK icons.

Downloadable apps use the PNG named by display[].iconResource under AppCenterServer/icons/. Keep the original vectors there alongside the PNGs. The OTA generator preserves aspect ratio and fits the thumbnail within 128 × 128 pixels. Downloadable icons have no APK drawable or minimum pixel size requirement. Keep their source credits and licenses in sources.json and NOTICES.md.

Record a pinned version URL/package SHA, member path and source SHA for upstream inputs. Ship built-in SVGs and their licenses with the APK. Preserve vendor PNG bytes and record provenance and licensing.

Generate PNGs from original SVGs with `rsvg-convert -w 512 -h 512` in `res/drawable-nodpi`, preserving transparency and aspect ratio. Keep vendor PNGs of at least 512 x 512 unchanged; conversion to SVG is not required. Update source and output SHAs in `sources.json` together. Bind icons through `display[].iconResource` in app recipes. The build generates the desktopId-to-drawable mapping.
