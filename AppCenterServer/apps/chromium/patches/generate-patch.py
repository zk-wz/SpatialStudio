#!/usr/bin/env python3
"""Generate a fixed-version patch without building or modifying source inputs."""
import argparse
import difflib
import hashlib
import json
from pathlib import Path

HERE = Path(__file__).resolve().parent
FILES = ['media/media_options.gni', 'media/renderers/BUILD.gn',
         'media/renderers/default_decoder_factory.cc']

def modifications(name, original):
    if name == FILES[0]:
        return original.replace('declare_args() {', '''declare_args() {
  # Explicit SpatialStudio build, CPU frames from an authenticated Host broker.
  # Does not enable a fake DRM/V4L2 device or alter software decoder fallback.
  use_spatialstudio_codec = false
''', 1)
    if name == FILES[1]:
        anchor = '  if (is_win) {'
        assert original.count(anchor) >= 1
        return original.replace(anchor, '''  if (use_spatialstudio_codec) {
    assert(is_linux, "SpatialStudio codec client requires Linux AF_UNIX")
    defines = [ "SPATIALSTUDIO_CODEC" ]
    sources += [
      "spatial_codec_client.cc",
      "spatial_codec_client.h",
      "spatial_video_decoder.cc",
      "spatial_video_decoder.h",
    ]
  }

''' + anchor, 1)
    anchor = '#if !BUILDFLAG(IS_ANDROID)\n#include "media/filters/decrypting_audio_decoder.h"'
    assert anchor in original
    original = original.replace(anchor, '''#if defined(SPATIALSTUDIO_CODEC)
#include "media/renderers/spatial_video_decoder.h"
#endif

''' + anchor, 1)
    anchor = '  // Prefer an external decoder since one will only exist if it is hardware'
    assert original.count(anchor) == 1
    return original.replace(anchor, '''#if defined(SPATIALSTUDIO_CODEC)
  // CPU VideoFrames need neither gpu_factories nor a NativePixmap/GBM device.
  // Initialize() verifies the Host and rejects unsupported/encrypted configs.
  // Keep every existing decoder below as a real fallback candidate.
  video_decoders->push_back(std::make_unique<SpatialVideoDecoder>());
#endif

''' + anchor)

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--source', type=Path, required=True)
    args = parser.parse_args()
    lock = json.loads((HERE / 'source-lock.json').read_text())
    result = []
    applied_hashes = {}
    for name in FILES:
        data = (args.source / name).read_bytes()
        if hashlib.sha256(data).hexdigest() != lock['sourceFiles'][name]:
            raise SystemExit('fixed source mismatch: ' + name)
        original = data.decode()
        applied_hashes[name] = hashlib.sha256(modifications(name, original).encode()).hexdigest()
        result.extend(difflib.unified_diff(original.splitlines(True),
            modifications(name, original).splitlines(True), fromfile='a/' + name, tofile='b/' + name))
    for file in sorted((HERE / 'payload').rglob('*')):
        if file.is_file():
            name = str(file.relative_to(HERE / 'payload'))
            result.extend(difflib.unified_diff([], file.read_text().splitlines(True),
                fromfile='/dev/null', tofile='b/' + name))
    patch = ''.join(result)
    (HERE / '0001-host-backed-cpu-video-decoder.patch').write_text(patch)
    lock['appliedSourceFiles'] = applied_hashes
    lock['patchSha256'] = hashlib.sha256(patch.encode()).hexdigest()
    lock['payloadFiles'] = {str(p.relative_to(HERE / 'payload')): hashlib.sha256(p.read_bytes()).hexdigest()
        for p in sorted((HERE / 'payload').rglob('*')) if p.is_file()}
    (HERE / 'source-lock.json').write_text(json.dumps(lock, indent=2) + '\n')

if __name__ == '__main__':
    main()
