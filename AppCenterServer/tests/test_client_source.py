import copy
from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'scripts'))
from client_source import validate_client_source, validate_bundle_source, BUNDLE_FIELDS


class ClientSourceTests(unittest.TestCase):
    def setUp(self):
        row = dict(appId='editor', desktopId='editor.desktop', packageName='editor',
                   version='1-1', launchProfileId='wayland-v1')
        self.registry = dict(apps=[row])
        self.catalog = dict(apps=[dict(row, validationStatus='candidate')],
                            rootfsVersion='a', environmentVersion='b')
        self.baseline = dict(rootfsVersion='a', environmentVersion='b')

    def test_matching_source_ignores_presentation_and_audit(self):
        self.registry['apps'][0]['name'] = '编辑器'
        validate_client_source(self.catalog, self.registry, self.baseline)

    def test_changed_contract_is_rejected(self):
        for field in ('appId', 'desktopId', 'packageName', 'version', 'launchProfileId'):
            with self.subTest(field=field):
                catalog = copy.deepcopy(self.catalog)
                catalog['apps'][0][field] = 'different'
                with self.assertRaisesRegex(ValueError, '客户端'):
                    validate_client_source(catalog, self.registry, self.baseline)

    def test_missing_official_application_is_rejected(self):
        self.catalog['apps'] = []
        with self.assertRaisesRegex(ValueError, '客户端'):
            validate_client_source(self.catalog, self.registry, self.baseline)

    def test_incompatible_baseline_is_rejected(self):
        self.baseline['environmentVersion'] = 'new-overlay'
        with self.assertRaisesRegex(ValueError, '环境版本'):
            validate_client_source(self.catalog, self.registry, self.baseline)


class BundleSourceTests(unittest.TestCase):
    def setUp(self):
        self.catalog = {k: k for k in BUNDLE_FIELDS}
        self.row = dict(packageName='remmina', version='1-1')
        self.registry = dict(entryPolicy=dict(packageName='entries', version='2-3'),
                             apps=[dict(packageName='remmina', extraPackages=['vnc'])])
        self.manifest = dict(self.catalog, **self.row, schemaVersion=2,
                             packages=[dict(name='entries', version='2-3'), dict(name='vnc', version='1-1')])

    def test_matching_bundle_contract(self):
        validate_bundle_source(self.manifest, self.row, self.catalog, self.registry)

    def test_same_app_version_with_changed_entry_policy_is_rejected(self):
        self.manifest['packages'][0]['version'] = '2-5'
        with self.assertRaisesRegex(ValueError, '入口'):
            validate_bundle_source(self.manifest, self.row, self.catalog, self.registry)

    def test_missing_optional_runtime_component_is_rejected(self):
        self.registry['apps'][0]['extraPackages'].append('freerdp')
        with self.assertRaisesRegex(ValueError, '附加运行包'):
            validate_bundle_source(self.manifest, self.row, self.catalog, self.registry)

    def test_different_signed_database_is_rejected(self):
        self.manifest['repositorySha256'] = 'another-release'
        with self.assertRaisesRegex(ValueError, '数据库'):
            validate_bundle_source(self.manifest, self.row, self.catalog, self.registry)
