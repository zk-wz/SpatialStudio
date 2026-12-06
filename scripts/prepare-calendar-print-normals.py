#!/usr/bin/env python3
"""Prepare Calendar's three Editor USDZ imports from the untouched Blender exchange.

Usage: uv run --with usd-core --with numpy scripts/prepare-calendar-print-normals.py CALENDAR_DIR
Then pack Calendar, NextMonth and PreviousMonth from Editor/Sources with spatialbundle
pack (no --compress-textures), retaining the original scene keys and lossless artwork.
"""
import argparse
from pathlib import Path
import tempfile
from zipfile import ZipFile

import numpy as np
from pxr import Sdf, Usd, UsdGeom, Vt


def prepare(source: Path, output: Path) -> None:
    # The crate and embedded textures must retain their original archive paths.
    with tempfile.TemporaryDirectory(dir=output.parents[2]) as directory, ZipFile(source) as archive:
        work = Path(directory)
        members = archive.namelist()
        crate = Path(archive.extract(members[0], work))
        stage = Usd.Stage.Open(str(crate))
        mesh = UsdGeom.Mesh.Get(stage, '/Calendar/Front_Stack/Plane_005')
        ink_faces = UsdGeom.Subset(mesh.GetPrim().GetChild('Underlay_Next')).GetIndicesAttr().Get()
        triangles = np.asarray(mesh.GetFaceVertexIndicesAttr().Get()).reshape(-1, 3)[ink_faces]
        corners = np.asarray(mesh.GetPointsAttr().Get())[triangles].astype(np.float64)
        # Blend the oriented triangle area vectors at each common point of the printed
        # surface only. Binding holes, the opposite face and stack walls do not vote.
        areas = np.cross(corners[:, 1] - corners[:, 0], corners[:, 2] - corners[:, 0])
        _, shared = np.unique(triangles.ravel(), return_inverse=True)
        smooth = np.zeros((shared.max() + 1, 3))
        np.add.at(smooth, shared.reshape(-1, 3), areas[:, None, :])
        smooth /= np.linalg.norm(smooth, axis=1, keepdims=True)
        normals = np.array(mesh.GetNormalsAttr().Get()).reshape(-1, 3, 3)
        normals[ink_faces] = smooth[shared].reshape(-1, 3, 3)
        mesh.GetNormalsAttr().Set(Vt.Vec3fArray.FromNumpy(normals.reshape(-1, 3)))
        stage.GetRootLayer().Save()
        package = work / output.name
        with Sdf.ZipFileWriter.CreateNew(str(package)) as writer:
            writer.AddFile(str(crate), members[0])
            for name in members[1:]:
                writer.AddFile(archive.extract(name, work), name)
        package.replace(output)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('calendar_dir', type=Path)
    root = parser.parse_args().calendar_dir
    for name in ('Calendar.usdz', 'Calendar_Forward.usdz', 'Calendar_Backward.usdz'):
        prepare(root / 'Exchange' / name, root / 'Editor' / 'Sources' / 'AI-Asset' / name)
