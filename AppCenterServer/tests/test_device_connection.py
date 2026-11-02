"""USB访问恢复的故障回归；使用ADB桩，不连接头显或启动应用。"""
import importlib.util
import json
from pathlib import Path
import subprocess
import sys
import unittest
from unittest.mock import MagicMock, patch

ROOT = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location('appcenter_device', ROOT/'AppCenterServer/scripts/device.py')
device = importlib.util.module_from_spec(spec)
spec.loader.exec_module(device)


class Config:
    data = {'appcenter': {}, 'appcenter_files': {}}
    values = {'appcenter.device_base_url': 'http://127.0.0.1:19421', 'appcenter.port': 14221,
              'appcenter_files.device_base_url': 'https://127.0.0.1:19422', 'appcenter_files.port': 14222}
    def get(self, key): return self.values[key]


class DeviceConnectionTest(unittest.TestCase):
    def setUp(self):
        self.cfg = Config()
        self.adb = MagicMock(serial='physical-test-device')
        self.adb.command.return_value.stdout = 'transport tcp:19421 tcp:31001\ntransport tcp:19422 tcp:31002\ntransport tcp:9999 tcp:9999\n'
        self.relay = {14221: 31001, 14222: 31002}
        self.selected = device.sections(self.cfg)

    def test_existing_mappings_are_left_untouched(self):
        self.assertFalse(device.ensure_mappings(self.adb, self.cfg, self.selected, self.relay))
        self.assertEqual([c.args[0] for c in self.adb.command.call_args_list], [['reverse', '--list']])

    def test_missing_and_stale_mappings_are_repaired_without_touching_unrelated_ports(self):
        self.adb.command.return_value.stdout = 'transport tcp:19421 tcp:2\ntransport tcp:9999 tcp:9999\n'
        self.assertTrue(device.ensure_mappings(self.adb, self.cfg, self.selected, self.relay))
        self.assertEqual([c.args[0] for c in self.adb.command.call_args_list], [
            ['reverse', '--list'], ['reverse', '--remove', 'tcp:19421'],
            ['reverse', 'tcp:19421', 'tcp:31001'], ['reverse', 'tcp:19422', 'tcp:31002']])

    def test_readonly_check_fails_on_missing_mapping_without_repair(self):
        self.adb.command.return_value.stdout = ''
        with self.assertRaisesRegex(RuntimeError, '缺失'):
            device.ensure_mappings(self.adb, self.cfg, self.selected, self.relay, check_only=True)
        self.adb.command.assert_called_once()

    def check(self, errors, *, readonly=False):
        http = MagicMock()
        http.health.side_effect = errors
        with patch.object(device.Adb, 'connect', return_value=self.adb), \
             patch.object(device, 'relay_ports', return_value=self.relay) as relay, \
             patch.object(device, 'DeviceHttp') as client:
            client.return_value.__enter__.return_value = http
            try:
                result = device.ensure_connection(self.cfg, check_only=readonly)
                return result, relay, http
            except Exception as error:
                return error, relay, http

    def test_mapping_record_does_not_hide_broken_transport(self):
        result, relay, http = self.check([device.CurlError('http', 7), None])
        self.assertTrue(result)
        self.assertEqual(http.health.call_count, 2)
        relay.assert_any_call(self.cfg, restart=True)
        http.supply.assert_called_once()

    def test_failed_repair_stops_after_one_attempt(self):
        result, relay, http = self.check([device.CurlError('http', 7), device.CurlError('http', 7)])
        self.assertIsInstance(result, device.CurlError)
        self.assertEqual(relay.call_count, 2)
        self.assertEqual(http.health.call_count, 2)
        http.supply.assert_not_called()

    def test_tls_or_http_errors_are_not_retried_as_usb_faults(self):
        for code in (60, 22):
            with self.subTest(code=code):
                result, relay, http = self.check([device.CurlError('https', code)])
                self.assertIsInstance(result, device.CurlError)
                self.assertEqual(relay.call_count, 1)
                self.assertEqual(http.health.call_count, 1)

    def test_readonly_health_failure_does_not_restart_relay(self):
        result, relay, http = self.check([device.CurlError('http', 7)], readonly=True)
        self.assertIsInstance(result, device.CurlError)
        self.assertEqual(relay.call_count, 1)
        self.assertEqual(http.health.call_count, 1)

    def test_health_rejects_wrong_service_even_when_ready(self):
        http = device.DeviceHttp(self.adb, self.cfg, self.selected)
        with patch.object(http, 'get', return_value=b'{"ready":true,"role":"wrong"}'):
            with self.assertRaisesRegex(RuntimeError, '不匹配'): http.health()

    def test_https_uses_public_ca_and_cleans_it_after_failure(self):
        self.cfg.path_value = lambda key: ROOT/'tmp/public-test-ca.pem'
        def command(args, **kwargs):
            if args[:3] == ['shell', 'command', '-v']:
                return subprocess.CompletedProcess(args, 0, '/system/bin/curl\n')
            if args[0] == 'shell' and len(args) == 2:
                self.assertIn('--cacert', args[1])
                self.assertIn("--noproxy '*'", args[1])
                self.assertNotIn('--insecure', args[1])
                return subprocess.CompletedProcess(args, 60, b'')
            return subprocess.CompletedProcess(args, 0, '')
        self.adb.command.side_effect = command
        with self.assertRaises(device.CurlError):
            with device.DeviceHttp(self.adb, self.cfg, self.selected) as http:
                remote = http.remote_ca
                http.get('https://127.0.0.1:19422/healthz')
        self.adb.command.assert_called_with(['shell', 'rm', '-f', remote], check=False, timeout=10)


class ServiceStartupTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        sys.path.insert(0, str(ROOT/'AppCenterServer/scripts'))
        spec = importlib.util.spec_from_file_location('appcenter_manager', ROOT/'AppCenterServer/scripts/service.py')
        cls.manager = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(cls.manager)

    def run_cli(self, *args, device_result=0):
        events = []
        with patch.object(sys, 'argv', ['service.py', *args]), \
             patch.object(self.manager, 'local_config', return_value=Config()), \
             patch.object(self.manager, 'prepare'), patch.object(self.manager, 'warn_missing'), \
             patch.object(self.manager, 'manage', side_effect=lambda action, role, cfg: events.append(role)), \
             patch.object(self.manager, 'device_watch', side_effect=lambda action, role='all': events.append('watch:'+action)), \
             patch.object(self.manager.subprocess, 'run', side_effect=lambda argv, **kw: (
                 events.append(argv) or subprocess.CompletedProcess(argv, device_result))) as run:
            error = None
            try: self.manager.main()
            except SystemExit as caught: error = caught
        return events, error

    def test_start_verifies_device_after_hosts_and_enables_recovery(self):
        events, error = self.run_cli('start')
        self.assertIsNone(error)
        self.assertEqual(events[:2], ['catalog', 'files'])
        self.assertIn('device.py', events[2][1])
        self.assertEqual(events[-1], 'watch:start')

    def test_failed_device_check_does_not_report_startup_success_but_keeps_recovery(self):
        events, error = self.run_cli('start', device_result=1)
        self.assertIsNotNone(error)
        self.assertIn('device_ready=false', str(error))
        self.assertEqual(events[-1], 'watch:start')

    def test_host_only_does_not_touch_device_or_watch(self):
        events, error = self.run_cli('start', '--host-only')
        self.assertIsNone(error)
        self.assertEqual(events, ['catalog', 'files'])

    def test_status_checks_real_device_access_without_repair(self):
        events, error = self.run_cli('status')
        self.assertIsNone(error)
        self.assertIn('--check-only', events[-1])
        self.assertIn('--health-only', events[-1])
        self.assertNotIn('watch:start', events)


if __name__ == '__main__': unittest.main()
