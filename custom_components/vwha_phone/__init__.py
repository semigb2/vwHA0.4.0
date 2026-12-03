"""Local VW phone bridge integration."""
from datetime import timedelta
import logging

from homeassistant.exceptions import ConfigEntryAuthFailed, HomeAssistantError
from homeassistant.helpers.aiohttp_client import async_get_clientsession
from homeassistant.helpers.update_coordinator import DataUpdateCoordinator, UpdateFailed

from .api import BridgeAuthError, BridgeError, PhoneClient

DOMAIN = 'vwha_phone'
PLATFORMS = ['sensor', 'number', 'climate']
LOGGER = logging.getLogger(__name__)


class PhoneCoordinator(DataUpdateCoordinator):
    def __init__(self, hass, entry, client):
        super().__init__(hass, LOGGER, name=DOMAIN, config_entry=entry, update_interval=timedelta(seconds=120))
        self.client = client
        self.entry_id = entry.entry_id

    async def _async_update_data(self):
        # A local polling cycle must not enter the UI during a control operation.
        if self.client.lock.locked():
            return self.data or {'available': False, 'values': {}}
        try:
            async with self.client.lock:
                return await self.client.request('/v1/state/full')
        except BridgeAuthError as error:
            raise ConfigEntryAuthFailed('Nieprawidłowy token mostu') from error
        except BridgeError as error:
            raise UpdateFailed('Telefon nie odpowiada na odczyt') from error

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
    return True


async def async_unload_entry(hass, entry):
    return await hass.config_entries.async_unload_platforms(entry, PLATFORMS)
