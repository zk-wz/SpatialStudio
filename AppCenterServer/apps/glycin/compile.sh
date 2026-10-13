#!/usr/bin/env bash
set -euo pipefail
app_dir="$(cd "$(dirname "$0")" && pwd)"
project="$(cd "$app_dir/../../.." && pwd)"
work="$app_dir/workspace/$1"
python3 "$app_dir/prepare-build.py" "$1"
export CARGO_HOME="$project/tools/cargo-home"
export RUSTUP_HOME="$project/tools/rustup-home"
export RUSTUP_TOOLCHAIN=1.92.0
export CARGO_TARGET_DIR="$work/target"
export PATH="$CARGO_HOME/bin:$project/tools/rustup-home/toolchains/1.92.0-x86_64-unknown-linux-gnu/bin:$PATH"
export TMPDIR="$work/tmp"
mkdir -p "$TMPDIR" "$work/product/lib" "$work/product/libexec" "$work/product/conf"
export PKG_CONFIG_ALLOW_CROSS=1
export PKG_CONFIG_SYSROOT_DIR="$work/sysroot"
export PKG_CONFIG_LIBDIR="$work/sysroot/usr/lib/pkgconfig:$work/sysroot/usr/share/pkgconfig"
export PKG_CONFIG_PATH=""
export CARGO_TARGET_AARCH64_UNKNOWN_LINUX_GNU_LINKER="$work/linker.sh"
cat > "$work/linker.sh" <<LINK
#!/usr/bin/env bash
exec aarch64-linux-gnu-gcc --sysroot="$work/sysroot" -Wl,-soname,libglycin-2.so.0 "\$@"
LINK
chmod +x "$work/linker.sh"
export RUSTFLAGS="-Cdebuginfo=0"
unset LD_LIBRARY_PATH LD_PRELOAD
cd "$work/source"
# Resolve the verified local crate substitution once; the original release versions remain pinned.
cargo metadata --format-version 1 > "$work/resolved-metadata.json"
# Separate builds prevent the proxy Tokio feature from changing the parent library runtime.
cargo build --locked --release --target aarch64-unknown-linux-gnu -p libglycin
cargo build --locked --release --target aarch64-unknown-linux-gnu -p glycin-host-proxy
cp "$work/target/aarch64-unknown-linux-gnu/release/libglycin.so" "$work/product/lib/libglycin-2.so.0"
cp "$work/target/aarch64-unknown-linux-gnu/release/glycin-host-proxy" "$work/product/libexec/glycin-host-proxy"
python3 - "$work" <<'PY'
import json,pathlib,subprocess,sys,tarfile,configparser
w=pathlib.Path(sys.argv[1])
# The extracted official sysroot has no conf files. Read only signed basis bytes.
basis=json.loads((w/'basis.json').read_text())
# The caller records the selected verified snapshot path in workspace before compile.
snapshot=pathlib.Path((w/'snapshot-path').read_text().strip())
found=set()
with tarfile.open(snapshot/'repo'/basis['filename']) as archive:
 for member in archive:
  if member.isfile() and member.name.startswith('usr/share/glycin-loaders/2+/conf.d/') and member.name.endswith('.conf'):
   config=configparser.ConfigParser(interpolation=None);config.optionxform=str
   config.read_string(archive.extractfile(member).read().decode())
   for group in ('loader:image/png','loader:image/svg+xml'):
    if group in config:
     found.add(group);config[group].clear()
     config[group]['Exec']='/usr/libexec/spatialstudio-image/glycin-host-proxy'
     config[group]['IsolationBackend']='android-isolated-v1'
   with (w/'product/conf'/pathlib.Path(member.name).name).open('w') as output:config.write(output)
if found!={'loader:image/png','loader:image/svg+xml'}:raise SystemExit('missing original loader declarations')
(w/'toolchain.json').write_text(json.dumps({
 'rustc':subprocess.check_output(['rustc','--version'],text=True).strip(),
 'crossGcc':subprocess.check_output(['aarch64-linux-gnu-gcc','--version'],text=True).splitlines()[0],
 'cargoLockSha256':__import__('hashlib').sha256((w/'source/Cargo.lock').read_bytes()).hexdigest()
},sort_keys=True,indent=2)+'\n')
PY
