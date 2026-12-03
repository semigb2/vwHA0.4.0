"""Local VW phone bridge integration."""
from contextvars import ContextVar
from datetime import timedelta
import logging

from homeassistant.exceptions import ConfigEntryAuthFailed, HomeAssistantError
from homeassistant.helpers.aiohttp_client import async_get_clientsession
from homeassistant.helpers.update_coordinator import DataUpdateCoordinator, UpdateFailed
from homeassistant.util import dt as dt_util

from .api import BridgeAuthError, BridgeError, PhoneClient

DOMAIN = 'vwha_phone'
PLATFORMS = ['sensor', 'number', 'climate', 'button']
DEFAULT_SCAN_INTERVAL = 30
MIN_SCAN_INTERVAL = 30
MAX_SCAN_INTERVAL = 3600
LOGGER = logging.getLogger(__name__)
MANUAL_READ = ContextVar('vwha_manual_read', default=False)


class PhoneCoordinator(DataUpdateCoordinator):
    def __init__(self, hass, entry, client):
        super().__init__(hass, LOGGER, name=DOMAIN, config_entry=entry,
                         update_interval=timedelta(seconds=entry.options.get('scan_interval', DEFAULT_SCAN_INTERVAL)))
        self.client = client
        self.entry_id = entry.entry_id
        self.last_successful_read = None
        self.last_read_attempt = None
        self.last_attempt_success = False

    async def _async_update_data(self):
        # A local polling cycle must not enter the UI during a control operation.
        if self.client.lock.locked():
            return self.data or {'available': False, 'values': {}}
        try:
            async with self.client.lock:
                self.last_read_attempt = dt_util.utcnow()
                self.last_attempt_success = False
                data = await self.client.request('/v1/state/full/manual' if MANUAL_READ.get() else '/v1/state/full')
                if data.get('available') and data.get('values'):
                    self.last_successful_read = dt_util.utcnow()
                    self.last_attempt_success = True
                return data
        except BridgeAuthError as error:
            raise ConfigEntryAuthFailed('Nieprawidłowy token mostu') from error
        except BridgeError as error:
            raise UpdateFailed('Telefon nie odpowiada na odczyt') from error

    async def async_manual_refresh(self):
        if self.client.lock.locked():
            raise HomeAssistantError('Trwa odczyt lub sterowanie telefonem. Spróbuj po jego zakończeniu.')
        previous_attempt = self.last_read_attempt
        token = MANUAL_READ.set(True)
        try:
            await self.async_refresh()
        finally:
            MANUAL_READ.reset(token)
        if self.last_read_attempt == previous_attempt:
            raise HomeAssistantError('Telefon jest zajęty. Odczyt nie został wykonany.')
        if not self.last_update_success or not self.last_attempt_success:
            raise HomeAssistantError('Nie udało się odczytać danych. Sprawdź połączenie, odblokowanie telefonu i aplikację VW.')

    async def async_control(self, action, **parameters):
        try:
            await self.client.command(action, **parameters)
        except BridgeError as error:
            raise HomeAssistantError(str(error)) from error
        finally:
            await self.async_request_refresh()


async def async_setup_entry(hass, entry):
    data = entry.data
    client = PhoneClient(async_get_clientsession(hass), data['host'], data['port'], data['token'])
    coordinator = PhoneCoordinator(hass, entry, client)
    await coordinator.async_config_entry_first_refresh()
    entry.runtime_data = coordinator
    await hass.config_entries.async_forward_entry_setups(entry, PLATFORMS)
    entry.async_on_unload(entry.add_update_listener(async_options_updated))
    return True


async def async_options_updated(hass, entry):
    coordinator = entry.runtime_data
    coordinator.update_interval = timedelta(seconds=entry.options.get('scan_interval', DEFAULT_SCAN_INTERVAL))
    await coordinator.async_request_refresh()


async def async_unload_entry(hass, entry):
    return await hass.config_entries.async_unload_platforms(entry, PLATFORMS)
