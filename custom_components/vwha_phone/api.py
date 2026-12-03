"""Authenticated phone API. Commands are never retried with a new identifier."""
import asyncio
import uuid

import aiohttp


class BridgeError(Exception):
    """Phone communication or command outcome error."""


class BridgeAuthError(BridgeError):
    """Invalid bridge token."""


class PhoneClient:
    def __init__(self, session, host, port, token):
        self.session = session
        self.base = f'http://{host}:{port}'
        self.token = token
        self.lock = asyncio.Lock()

    async def request(self, path, body=None):
        try:
            async with self.session.request(
                'POST' if body is not None else 'GET', self.base + path,
                headers={'X-Token': self.token}, json=body,
                timeout=aiohttp.ClientTimeout(total=100 if path.endswith('/full') else 15),
            ) as response:
                if response.status == 403:
                    raise BridgeAuthError('invalid_token')
                data = await response.json()
                if response.status >= 400:
                    raise BridgeError(f'phone_http_{response.status}')
                if not isinstance(data, dict):
                    raise BridgeError('invalid_phone_response')
                return data
        except (aiohttp.ClientError, TimeoutError, ValueError) as error:
            raise BridgeError('phone_connection_failed') from error

    async def command(self, action, **parameters):
        identifier = uuid.uuid4().hex
        async with self.lock:
            try:
                job = await self.request('/v1/commands', {'id': identifier, 'action': action, **parameters})
                for _ in range(150):
                    if job.get('status') not in ('pending', 'running'):
                        if job.get('status') != 'app_confirmed':
                            raise BridgeError(f'command_{job.get("status", "unknown")}_id_{identifier}_check_vw_app')
                        return job.get('result', {})
                    await asyncio.sleep(2)
                    job = await self.request('/v1/commands/' + identifier)
            except BridgeAuthError:
                raise
            except BridgeError as error:
                raise BridgeError(f'command_outcome_check_id_{identifier}_in_phone_panel') from error
            raise BridgeError(f'command_still_running_id_{identifier}_do_not_repeat')
