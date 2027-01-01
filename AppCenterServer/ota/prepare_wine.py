"""Export the published Wine selection without building an APK or accessing the network."""
import argparse
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[2]
sys.path[:0] = [str(ROOT / "scripts"), str(ROOT / "scripts/initial-software")]
from prepare import write
from wine_manifest import wine_manifest


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    document = wine_manifest(ROOT)
    write(args.output, document)
    print("Wine", document["selection"]["targetVersion"])


if __name__ == "__main__":
    main()
