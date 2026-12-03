"""Explicit, read-only protocol checks against a running phone bridge.

VWHA_TEST_URL and VWHA_TEST_TOKEN_FILE must be set; ordinary discovery skips them.
No vehicle commands, app taps or credential reads are performed.
"""
import json
import os
from pathlib import Path
import unittest
import urllib.error
import urllib.request

URL = os.environ.get('VWHA_TEST_URL')
TOKEN_FILE = os.environ.get('VWHA_TEST_TOKEN_FILE')


@unittest.skipUnless(URL and TOKEN_FILE, 'Set explicit phone test URL and token file')
class PhoneApiTests(unittest.TestCase):
    def request(self, path, token=True, data=None, method=None, extra_headers=None):
        headers = {'X-Token': Path(TOKEN_FILE).read_text().strip()} if token else {}
        headers.update(extra_headers or {})
        req = urllib.request.Request(URL + path, headers=headers, data=data, method=method)
        try:
            response = urllib.request.urlopen(req, timeout=40)
        except urllib.error.HTTPError as error:
            response = error
        with response:
            return response.status, json.load(response)

    def test_health_is_protected(self):
        self.assertEqual(self.request('/health', token=False)[0], 403)
        self.assertEqual(self.request('/health', extra_headers={'X-Token': 'incorrect'})[0], 403)

    def test_health_matches_ha_bridge_contract(self):
        status, body = self.request('/health')
        self.assertEqual(status, 200)
        self.assertIs(body['connected'], True)
        self.assertTrue(body['serial'])

    def test_device_version(self):
        status, body = self.request('/v1/device')
        self.assertEqual(status, 200)
        self.assertNotEqual(body['app_version'], 'unknown')

    def test_shell_contract_unicode_and_exit_status(self):
        status, body = self.request('/shell', data="printf 'zażółć'; printf 'diagnostic' >&2; exit 7".encode())
        if self.request('/health')[1].get('transport') == 'android-accessibility':
            self.assertEqual(status, 501)
            return
        self.assertEqual(status, 200)
        self.assertEqual(body, {'stdout': 'zażółć', 'stderr': 'diagnostic', 'rc': 7})

    def test_shell_requires_token(self):
        self.assertEqual(self.request('/shell', token=False, data=b'printf forbidden')[0], 403)

    def test_empty_command_is_rejected(self):
        native=self.request('/health')[1].get('transport') == 'android-accessibility'
        self.assertEqual(self.request('/shell', data=b'')[0], 501 if native else 400)

    def test_oversized_request_is_rejected(self):
        self.assertEqual(self.request('/shell', data=b'x' * 65537)[0], 413)

    def test_unknown_endpoint_is_not_a_command(self):
        self.assertEqual(self.request('/unknown', data=b'printf unused')[0], 404)

    def test_snapshot_is_explicit_about_data_age(self):
        status, body = self.request('/v1/state')
        self.assertEqual(status, 200)
        self.assertEqual(body['source'], 'visible_app_screen')
        self.assertIn('observed_at', body)
        self.assertIsNone(body['vehicle_reported_at'])
        self.assertIsInstance(body['available'], bool)

    def test_commands_require_authentication(self):
        self.assertEqual(self.request('/v1/commands', token=False, data=b'{}')[0], 403)

    def test_invalid_charge_limit_rejected_before_ui(self):
        payload = {'id': 'test_invalid_limit', 'action': 'charge_limit', 'percent': 55}
        self.assertEqual(self.request('/v1/commands', data=json.dumps(payload).encode())[0], 400)

    def test_invalid_temperature_rejected_before_ui(self):
        payload = {'id': 'test_invalid_temp', 'action': 'temperature', 'temperature_c': 23.2}
        self.assertEqual(self.request('/v1/commands', data=json.dumps(payload).encode())[0], 400)

    def test_malformed_command_rejected(self):
        self.assertEqual(self.request('/v1/commands', data=b'not json')[0], 400)

    def test_unknown_command_status(self):
        self.assertEqual(self.request('/v1/commands/nonexistent')[0], 404)


if __name__ == '__main__':
    unittest.main()
