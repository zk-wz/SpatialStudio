"""Static-contract and production-input boundary regressions; no device/network work."""
import importlib.util
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

ROOT=Path(__file__).resolve().parents[1]
spec=importlib.util.spec_from_file_location('initial_prepare',ROOT/'scripts/initial-software/prepare.py')
import sys
sys.path.insert(0,str(ROOT/'scripts/initial-software'))
prepare=importlib.util.module_from_spec(spec);spec.loader.exec_module(prepare)

class PatchSelectionTests(unittest.TestCase):
    def test_rejects_mutable_baseline(self):
        selection=json.loads((ROOT/'versions/environment-patches.json').read_text())
        selection['baselineVersion']='261103'
        with self.assertRaises(ValueError): prepare.validate_selection(selection)

    def test_rejects_missing_or_unordered_patch_versions(self):
        selection=json.loads((ROOT/'versions/environment-patches.json').read_text())
        selection['selectedPatches']=['261103','261102-1']
        with self.assertRaises(ValueError): prepare.validate_selection(selection)

    def test_compilation_has_no_producer_or_transport_dependency(self):
        with patch.object(prepare,'write'), patch.object(prepare,'produce',side_effect=AssertionError('must not produce')):
            prepare.compile_manifest()

if __name__=='__main__': unittest.main()
