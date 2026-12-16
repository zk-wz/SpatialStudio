#!/usr/bin/env bash
set -euo pipefail
tools="$1"
platform="$2"
out="$3"
mkdir -p "$out/res/drawable-nodpi" "$out/classes" "$out/assets"
cp src/main/res/mipmap-xxxhdpi/ic_spatial_launcher.png "$out/res/drawable-nodpi/icon.png"
"$tools/aapt2" compile --dir "$out/res" -o "$out/res.zip"
"$tools/aapt2" link -o "$out/assets/shortcut-template.zip" -I "$platform" --manifest src/shortcut/AndroidManifest.xml "$out/res.zip"
javac --release 11 -classpath "$platform" -d "$out/classes" src/shortcut/Open.java
"$tools/d8" --lib "$platform" --min-api 35 --output "$out/assets" "$out/classes/com/zkwz/shortcut/Open.class"
mv "$out/assets/classes.dex" "$out/assets/shortcut.dex"
