"""Configure a local IPv4 phone and its bridge token."""
from ipaddress import IPv4Address
import voluptuous as vol
from homeassistant import config_entries
from homeassistant.helpers import selector
from homeassistant.helpers.aiohttp_client import async_get_clientsession
from homeassistant.core import callback
from . import DOMAIN, DEFAULT_SCAN_INTERVAL, MIN_SCAN_INTERVAL, MAX_SCAN_INTERVAL
from .api import BridgeAuthError, BridgeError, PhoneClient


class PhoneConfigFlow(config_entries.ConfigFlow, domain=DOMAIN):
    VERSION = 1

    @staticmethod
    @callback
    def async_get_options_flow(config_entry):
        return PhoneOptionsFlow()

    async def async_step_user(self, user_input=None):
        return await self._form('user', user_input)

    async def async_step_reconfigure(self, user_input=None):
        return await self._form('reconfigure', user_input)

    async def async_step_reauth(self, entry_data):
        return await self.async_step_reauth_confirm()

    async def async_step_reauth_confirm(self, user_input=None):
        return await self._form('reauth_confirm', user_input)

    async def _form(self, step, user_input):
        errors = {}
        entry = self.hass.config_entries.async_get_entry(self.context.get('entry_id', '')) if step != 'user' else None
        defaults = entry.data if entry else {}
        if user_input is not None:
            try:
                host = str(IPv4Address(user_input['host'].strip()))
                token = user_input['token'].strip()
                if len(token) < 32:
                    raise BridgeAuthError()
                client = PhoneClient(async_get_clientsession(self.hass), host, user_input['port'], token)
                health = await client.request('/health')
                if not health.get('connected'):
                    raise BridgeError()
            except BridgeAuthError:
                errors['base'] = 'invalid_auth'
            except (BridgeError, ValueError):
                errors['base'] = 'cannot_connect'
            else:
                unique_id = health.get('serial')
                if not unique_id:
                    errors['base'] = 'cannot_connect'
                elif entry is not None:
                    if entry.unique_id and entry.unique_id != unique_id:
                        return self.async_abort(reason='wrong_device')
                    return self.async_update_reload_and_abort(entry, data_updates={'host': host, 'port': user_input['port'], 'token': token})
                else:
                    await self.async_set_unique_id(unique_id)
                    self._abort_if_unique_id_configured()
                    return self.async_create_entry(title='Volkswagen przez telefon', data={'host': host, 'port': user_input['port'], 'token': token})
        return self.async_show_form(step_id=step, errors=errors, data_schema=vol.Schema({
            vol.Required('host', default=defaults.get('host', '192.168.0.185')): str,
            vol.Required('port', default=defaults.get('port', 8129)): vol.All(vol.Coerce(int), vol.Range(min=1, max=65535)),
            vol.Required('token'): selector.TextSelector(selector.TextSelectorConfig(type=selector.TextSelectorType.PASSWORD)),
        }))


class PhoneOptionsFlow(config_entries.OptionsFlow):
    async def async_step_init(self, user_input=None):
        schema = vol.Schema({
            vol.Required('scan_interval', default=self.config_entry.options.get('scan_interval', DEFAULT_SCAN_INTERVAL)):
                vol.All(vol.Coerce(int), vol.Range(min=MIN_SCAN_INTERVAL, max=MAX_SCAN_INTERVAL)),
        })
        errors = {}
        if user_input is not None:
            try:
                values = schema(user_input)
            except vol.Invalid:
                errors['base'] = 'invalid_interval'
            else:
                return self.async_create_entry(title='', data={**self.config_entry.options, **values})
        return self.async_show_form(step_id='init', data_schema=schema, errors=errors)
