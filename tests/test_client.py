"""The HA API client against an isolated HTTP server, without a running HA."""
import importlib.util
from pathlib import Path
import unittest

try:
    import aiohttp
    from aiohttp import web
except ImportError:
    aiohttp = None


@unittest.skipUnless(aiohttp, 'Install requirements-test.txt')
class ClientTests(unittest.IsolatedAsyncioTestCase):
    async def asyncSetUp(self):
        path = Path(__file__).resolve().parents[1] / 'custom_components/vwha_phone/api.py'
        spec = importlib.util.spec_from_file_location('vwha_api_test', path)
        self.module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(self.module)
        self.received = []
        self.status = 'app_confirmed'
        self.force_status = None
        self.force_reason = 'failure'
        self.outcome = {'submitted': False}

        async def handler(request):
            if request.headers.get('X-Token') != 'secret-test-token':
                return web.json_response({'error': 'invalid_token'}, status=403)
            if self.force_status:
                return web.json_response({'error': self.force_reason}, status=self.force_status)
            if request.method == 'POST':
                self.received.append(await request.json())
                return web.json_response({'status': self.status, 'result': self.outcome}, status=202)
            return web.json_response({'connected': True, 'status': self.status, 'result': self.outcome})

        app = web.Application()
        app.router.add_route('*', '/{path:.*}', handler)
        self.runner = web.AppRunner(app)
        await self.runner.setup()
        site = web.TCPSite(self.runner, '127.0.0.1', 0)
        await site.start()
        port = site._server.sockets[0].getsockname()[1]
        self.session = aiohttp.ClientSession()
        self.client = self.module.PhoneClient(self.session, '127.0.0.1', port, 'secret-test-token')

    async def asyncTearDown(self):
        await self.session.close()
        await self.runner.cleanup()

    async def test_token_header_and_health(self):
        self.assertTrue((await self.client.request('/health'))['connected'])

    async def test_bad_token_is_distinct_from_connection_failure(self):
        self.client.token = 'incorrect'
        with self.assertRaises(self.module.BridgeAuthError):
            await self.client.request('/health')

    async def test_command_is_submitted_once_with_identifier(self):
        result = await self.client.command('charge_limit', percent=80)
        self.assertFalse(result['submitted'])
        self.assertEqual(len(self.received), 1)
        self.assertEqual(self.received[0]['percent'], 80)
        self.assertEqual(len(self.received[0]['id']), 32)

    async def test_unknown_outcome_is_not_replayed(self):
        self.status = 'unknown'
        with self.assertRaises(self.module.BridgeError):
            await self.client.command('climate', enabled=True)
        self.assertEqual(len(self.received), 1)

    async def test_error_does_not_expose_token(self):
        self.force_status = 503
        with self.assertRaises(self.module.BridgeError) as caught:
            await self.client.request('/health')
        self.assertNotIn(self.client.token, str(caught.exception))

    async def test_unconfirmed_save_keeps_phone_reason_and_values(self):
        self.status = 'unknown'
        self.outcome = {'error': 'save_sent_limit_not_confirmed', 'submitted': True,
                        'requested_percent': 100, 'observed_percent': 90}
        with self.assertRaises(self.module.BridgeCommandError) as caught:
            await self.client.command('charge_limit', percent=100)
        message = str(caught.exception)
        self.assertIn('45 sekund', message)
        self.assertIn('100%', message)
        self.assertIn('90%', message)
        self.assertIn(self.received[0]['id'], message)
        self.assertNotIn('Utracono połączenie', message)
        self.assertEqual(len(self.received), 1)

    async def test_dialog_is_actionable_without_automatic_retry(self):
        self.status = 'failed'
        self.outcome = {'error': 'energy_warning_requires_attention', 'submitted': False}
        with self.assertRaises(self.module.BridgeCommandError) as caught:
            await self.client.command('charge_limit', percent=100)
        self.assertIn('ostrzeżenie o zużyciu energii', str(caught.exception))
        self.assertEqual(len(self.received), 1)

    async def test_unrecognised_error_text_cannot_echo_token(self):
        self.status = 'unknown'
        self.outcome = {'error': self.client.token, 'submitted': True}
        with self.assertRaises(self.module.BridgeCommandError) as caught:
            await self.client.command('charge_limit', percent=100)
        self.assertNotIn(self.client.token, str(caught.exception))

    async def test_busy_rejection_is_not_reported_as_lost_connection(self):
        self.force_status = 409
        self.force_reason = 'another_command_is_running'
        with self.assertRaises(self.module.BridgeRequestError) as caught:
            await self.client.command('charge_limit', percent=100)
        self.assertIn('inną komendę', str(caught.exception))
        self.assertEqual(self.received, [])
