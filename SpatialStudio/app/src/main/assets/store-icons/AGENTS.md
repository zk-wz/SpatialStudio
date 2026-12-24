# Built-in App Center icons

Maintain only static APK icons, original vectors and source licenses here. App distribution, curation review and network downloads are out of scope.

Record a pinned version URL/package SHA, member path and source SHA for upstream inputs. Ship original SVGs and their licenses with the APK. Preserve vendor PNG bytes and record provenance and licensing.

Generate PNGs from original SVGs with `rsvg-convert -w 512 -h 512` in `res/drawable-nodpi`, preserving transparency and aspect ratio. Keep vendor PNGs of at least 512 x 512 unchanged; conversion to SVG is not required. Update source and output SHAs in `sources.json` together. Bind icons through `display[].iconResource` in app recipes. The build generates the desktopId-to-drawable mapping.
