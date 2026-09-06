#!/usr/bin/env python3
"""Host regressions for driver upgrade identity and locked build inputs."""
import hashlib
import json
import re
import unittest
from pathlib import Path

from smoke_device import matches_mesa_driver

ROOT = Path(__file__).resolve().parents[1]


class MesaUpgradeTest(unittest.TestCase):
    def test_mesa_patch_hashes(self):
        mesa = json.loads((ROOT / "versions/manifest.json").read_text())["upstream"]["mesa"]
        for patch in mesa["patches"]:
            self.assertEqual(
                hashlib.sha256((ROOT / patch["file"]).read_bytes()).hexdigest(),
                patch["sha256"],
                patch["file"],
            )

    def test_exact_driver_version(self):
        vk = "vk-probe device=Adreno (TM) 840 driver=turnip Mesa driver driverinfo=Mesa 26.2.2 api=1.4.354"
        egl = "egl-probe GL_VENDOR=Mesa GL_RENDERER=zink Vulkan 1.4(Adreno (TM) 840 (MESA_TURNIP)) GL_VERSION=OpenGL ES 3.2 Mesa 26.2.2"
        for probe, output in (("vk", vk), ("egl", egl)):
            self.assertTrue(matches_mesa_driver(output, probe, "26.2.2"))
            self.assertFalse(matches_mesa_driver(output, probe, "26.1.6"))
            self.assertFalse(matches_mesa_driver(output.replace("26.2.2", "26.2.20"), probe, "26.2.2"))
        self.assertFalse(matches_mesa_driver(egl.replace("zink", "llvmpipe"), "egl", "26.2.2"))
        self.assertFalse(matches_mesa_driver("turnip Mesa 26.2.2", "vk", "26.2.2"))

    def test_locked_build_inputs_agree(self):
        mesa = json.loads((ROOT / "versions/manifest.json").read_text())["upstream"]["mesa"]
        for path, version_key in (
            ("scripts/build-mesa-linux.sh", "version"),
            ("scripts/mesa/build-in-wsl.sh", "MESA_VERSION"),
        ):
            source = (ROOT / path).read_text()
            self.assertIn(f'{version_key}="{mesa["version"]}"', source)
            self.assertIn(mesa["sha256"], source)
        provision = (ROOT / "SpatialStudio/runtime-supervisor/src/main/kotlin/com/zkwz/spatialstudio/supervisor/GuestProvisioner.kt").read_text()
        self.assertIn(f'mesa-{mesa["version"]}', provision)
        self.assertRegex(provision, r'GPU_PROVISION_REV\s*=\s*"[^"\n]*' + re.escape(mesa["version"]))


if __name__ == "__main__":
    unittest.main()
