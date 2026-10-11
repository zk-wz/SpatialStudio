#!/usr/bin/env python3
"""Compile the actual patch pool and check bounded immutable-image leases."""
import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile

HERE = Path(__file__).resolve().parent
PATCHES = HERE.parent
patch = (PATCHES / '0004-software-opaque-texture-prescale.patch').read_bytes()
lock = json.loads((PATCHES / 'prescale-lock.json').read_text())
assert hashlib.sha256(patch).hexdigest() == lock['patchSha256']
added = '\n'.join(line[1:] for line in patch.decode().splitlines() if line.startswith('+') and not line.startswith('+++'))
start = added.index('class SoftwarePrescalePool :')
end = added.index('\n};', start) + len('\n};')
code = added[start:end]
program = '#include <cassert>\n#include <cstdint>\n#include <memory>\n#include <mutex>\n#include <vector>\n#include <thread>\n' + code + r'''
int main() {
  auto pool = std::make_shared<SoftwarePrescalePool>();
  std::vector<std::shared_ptr<SoftwarePrescalePool::Buffer>> frames;
  for (int i = 0; i < 8; ++i) {
    auto buffer = pool->Acquire(); assert(buffer);
    buffer->resize(1532 * 862 * 4);
    (*buffer)[0] = static_cast<uint8_t>(i);
    frames.push_back(std::move(buffer));
  }
  assert(!pool->Acquire());
  auto image_owner = frames[0];
  auto* pixels = image_owner->data();
  frames[0].reset();
  assert(!pool->Acquire()); // Renderer release cannot invalidate image pixels.
  assert((*image_owner)[0] == 0);
  std::thread release([owner = std::move(image_owner)]() mutable { owner.reset(); });
  release.join();
  auto reused = pool->Acquire(); assert(reused && reused->data() == pixels);
  assert(!pool->Acquire());
  std::weak_ptr<SoftwarePrescalePool> alive = pool;
  pool.reset(); assert(!alive.expired());
  for (int i = 1; i < 8; ++i) assert((*frames[i])[0] == i);
  frames.clear(); assert(!alive.expired());
  reused.reset(); assert(alive.expired());
}
'''
workspace = PATCHES.parent / 'workspace' / 'render-pool-tests'
workspace.mkdir(parents=True, exist_ok=True)
with tempfile.TemporaryDirectory(dir=workspace) as directory:
    directory = Path(directory)
    source = directory / 'main.cc'
    binary = directory / 'pool-test'
    source.write_text(program)
    subprocess.run([os.environ.get('CXX', 'c++'), '-std=c++20', '-O2', '-pthread', str(source), '-o', str(binary)], check=True)
    subprocess.run([str(binary)], check=True)
print('Actual rendering pool: 8-slot bound / held ownership / reuse / thread release / lifetime PASS; Skia/device unverified')
