"""Resolve the repository filename without changing the recipe or package version."""
from pathlib import Path
import re
import sys


def version_lock_path(directory: Path, version: str) -> Path:
    # Keep the bundle spelling for numeric epochs. Escape literal underscores first
    # so that e.g. 1:0 and 1_0 always select different files.
    stem = version.replace('_', '__').replace('+', '_plus_')
    stem = re.sub(r':(?=[0-9])', '_', stem).replace(':', '_colon_')
    return directory / 'versions' / f'{stem}.json'


if __name__ == '__main__':
    print(version_lock_path(Path(sys.argv[1]), sys.argv[2]))
