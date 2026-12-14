"""Static-contract and production-input boundary regressions; no device/network work."""
import importlib.util
import json
import shutil
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

ROOT=Path(__file__).resolve().parents[1]
spec=importlib.util.spec_from_file_location('initial_prepare',ROOT/'scripts/initial-software/prepare.py')
import sys
sys.path.insert(0,str(ROOT/'scripts/initial-software'))
prepare=importlib.util.module_from_spec(spec);spec.loader.exec_module(prepare)
from contract import load_recipe
template_spec=importlib.util.spec_from_file_location('patch_template',ROOT/'scripts/new-environment-patch.py')
template=importlib.util.module_from_spec(template_spec);template_spec.loader.exec_module(template)


class PatchTemplateTests(unittest.TestCase):
    def test_generated_recipe_is_admitted_but_unfinished_payload_cannot_be_packaged(self):
        with tempfile.TemporaryDirectory(dir=ROOT/'tmp') as temporary:
            root=Path(temporary)
            (root/'tmp').mkdir()
            shutil.copytree(ROOT/'environment-patches/templates',root/'environment-patches/templates')
            with patch.object(template,'ROOT',root), patch.object(prepare,'ROOT',root):
                recipe=template.create('261105','261103','configure-component','配置共享组件',
                    'Configure shared component',1048576)
                meta,plan,progress=load_recipe(recipe)
                self.assertEqual(meta['version'],'261105')
                self.assertEqual(plan['operations'][0]['component'],progress['steps'][0]['id'])
                payload=recipe/'workspace/output/payload'
                payload.mkdir(parents=True)
                shutil.copyfile(recipe/'steps.py',payload/'steps.py')
                with self.assertRaisesRegex(ValueError,'Complete patch'):
                    prepare.produce('261105',payload,recipe/'workspace/final')
                with self.assertRaisesRegex(ValueError,'already exists'):
                    template.create('261105','261103','configure-component','配置共享组件',
                        'Configure shared component',1048576)

class PatchSelectionTests(unittest.TestCase):
    def local_recipe(self, root):
        root=Path(root)
        (root/'tmp').mkdir()
        shutil.copytree(ROOT/'environment-patches/templates',root/'environment-patches/templates')
        with patch.object(template,'ROOT',root):
            return template.create('261106','261105','configure-component','配置共享组件',
                'Configure shared component',1048576)

    def test_combined_and_script_executors_follow_the_common_contract(self):
        for name in ('environment', 'wine'):
            selection = json.loads((ROOT/'versions'/f'{name}-patches.json').read_text())
            for identity in selection['selectedPatches']:
                load_recipe(ROOT/'environment-patches'/identity)
        with tempfile.TemporaryDirectory(dir=ROOT/'tmp') as temporary:
            load_recipe(self.local_recipe(temporary))

    def test_rejects_progress_operation_or_offline_policy_drift(self):
        for mutation in ('progress', 'operations', 'network', 'preserve'):
            with self.subTest(mutation=mutation), tempfile.TemporaryDirectory(dir=ROOT/'tmp') as temporary:
                recipe=self.local_recipe(temporary)
                name='progress.json' if mutation=='progress' else 'install-plan.json'
                body=json.loads((recipe/name).read_text())
                if mutation=='progress': body['steps'][0]['id']='undeclared-step'
                elif mutation=='operations': body['operations'][0]['component']='undeclared-step'
                elif mutation=='network': body['networkAtRuntime']=True
                else: body['preserve']=[]
                (recipe/name).write_text(json.dumps(body))
                with self.assertRaises(ValueError): load_recipe(recipe)

    def test_rejects_missing_script_postcondition(self):
        with tempfile.TemporaryDirectory(dir=ROOT/'tmp') as temporary:
            recipe=self.local_recipe(temporary)
            (recipe/'verify.sh').unlink()
            with self.assertRaises(ValueError): load_recipe(recipe)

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

    def test_pending_device_coverage_does_not_block_debug_or_claim_release_acceptance(self):
        with patch.object(prepare,'write'):
            prepare.compile_manifest()
            with self.assertRaisesRegex(ValueError,'Release requires verified'):
                prepare.compile_manifest(require_verified_coverage=True)

if __name__=='__main__': unittest.main()
