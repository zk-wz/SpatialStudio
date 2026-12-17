#!/usr/bin/env python3
"""Host regressions for driver upgrade identity and locked build inputs."""
import hashlib
import json
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


class MesaUpgradeTest(unittest.TestCase):
    def test_mesa_patch_hashes(self):
        mesa = json.loads((ROOT / "versions/manifest.json").read_text())["upstream"]["mesa"]
        self.assertEqual(
            [p["file"] for p in mesa["patches"]],
            sorted(str(p.relative_to(ROOT)) for p in (ROOT / "upstream/patches/mesa").glob("*.patch")),
        )
        for patch in mesa["patches"]:
            self.assertEqual(
                hashlib.sha256((ROOT / patch["file"]).read_bytes()).hexdigest(),
                patch["sha256"],
                patch["file"],
            )

    def test_locked_build_inputs_agree(self):
        mesa = json.loads((ROOT / "versions/manifest.json").read_text())["upstream"]["mesa"]
        self.assertEqual(mesa["source"], f'https://archive.mesa3d.org/mesa-{mesa["version"]}.tar.xz')
        self.assertRegex(mesa["sha256"], r"^[a-f0-9]{64}$")


if __name__ == "__main__":
    unittest.main()
