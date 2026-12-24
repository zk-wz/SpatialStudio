# Shared image decoding

Decode PNG/SVG only in a real Android `isolatedProcess`. Accept bounded encoded bytes and explicitly granted font bytes; return bounded RGBA. Never open paths, access the network or depend on the guest filesystem or SRT virtual identity. The host owns FD sealing, protocol, isolated process lifecycle and timeouts. The guest proxy only passes bytes and checks results, never parses images. Explicitly fail on unsupported formats, unavailable external resources, exceeded budgets or missing isolation. Never silently omit content or fall back to the main process.

Pin dependencies in `Cargo.toml` and `Cargo.lock`. The manifest pins the usvg source and shared CSS precedence patch. Generate them with the preparation script, never by editing the registry cache. Unit tests establish actual pixel results and malicious input rejection, not device isolation, sealing or GIMP startup. PNG/SVG support does not establish all Glycin formats or editing workflows.

## PNG

Standalone PNG supports bounded eXIf/TIFF metadata. Check byte order, offsets, directory cycles and budgets. Apply all eight main-image Orientation values to RGBA before scaling. Default to 1 and never apply thumbnail orientation to the main image. Accept only sRGB Exif color declarations. Explicitly reject unknown color conversions, ICC/cICP, 16-bit images and animation. Read metadata after IDAT and check ancillary chunk CRCs; do not silently discard damaged orientation data. Continue to reject Exif in PNGs embedded in SVG to prevent downstream orientation loss. Never special-case resource digests, names or apps.

## XInclude

Support only UTF-8 base64 XML data URIs, `parse=xml` and insertion of the entire root element. Preserve namespaces, CSS and nested SVG. No file/network access, XPointer, fallback or text inclusion. Suppress xml:base/lang fixups. Limit original input plus decoded includes to 32 MiB total, cumulative nodes to 100000, inclusion depth to 8, final XML depth to 128 and expanded output to 32 MiB. Fail explicitly on unknown operations or exceeded limits; never ignore content to claim success or special-case apps.
