"""Compose the rig's two authored one-second clips into its one bound USD animation.

Run with OpenUSD's Python bindings. HoverOpen and TearOff remain editable inside
this Editor source asset; run this again after changing either authored clip.
"""
from pathlib import Path
from tempfile import TemporaryDirectory
from zipfile import ZipFile

from pxr import Sdf, Usd, UsdSkel


RIG = Path(__file__).resolve().parent / "Sources/AI-Asset/DeskNoteMotionFade_1.usdz"


def compose(stage):
    second = stage.GetTimeCodesPerSecond()
    for skeleton in [prim for prim in stage.Traverse() if prim.IsA(UsdSkel.Skeleton)]:
        hover = skeleton.GetChild("HoverOpen")
        tear = skeleton.GetChild("TearOff")
        path = skeleton.GetPath().AppendChild("BookPlayback")
        animation = UsdSkel.Animation.Define(stage, path)
        animation.CreateJointsAttr(hover.GetAttribute("joints").Get())
        for channel in ("rotations", "translations", "scales"):
            dest = animation.GetPrim().GetAttribute(channel)
            dest.Clear()
            for clip, offset in ((hover, 0), (tear, second)):
                source = clip.GetAttribute(channel)
                for t in sorted({0, second, *source.GetTimeSamples()}):
                    dest.Set(source.Get(t), t + offset)
        skeleton.GetRelationship("skel:animationSource").SetTargets([path])
    stage.SetEndTimeCode(2 * second)
    stage.GetRootLayer().Save()


def main():
    with TemporaryDirectory(dir=RIG.parent) as temp:
        root = Path(temp)
        with ZipFile(RIG) as source:
            members = source.namelist()
            source.extractall(root)
        compose(Usd.Stage.Open(str(root / members[0])))
        packed = root / RIG.name
        with Sdf.ZipFileWriter.CreateNew(str(packed)) as archive:
            for name in members:
                archive.AddFile(str(root / name), name)
        packed.replace(RIG)


if __name__ == "__main__":
    main()
