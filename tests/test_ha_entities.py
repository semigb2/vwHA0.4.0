"""Optional compatibility checks with real Home Assistant entity classes."""
import importlib.util
import unittest
import asyncio
from datetime import timedelta
from types import MappingProxyType
from unittest.mock import AsyncMock, PropertyMock, patch

HAS_HA = importlib.util.find_spec('homeassistant') is not None


@unittest.skipUnless(HAS_HA, 'Optional: run in a Home Assistant Python environment')
class EntityCompatibilityTests(unittest.IsolatedAsyncioTestCase):
    async def asyncSetUp(self):
        from homeassistant.core import HomeAssistant
        from homeassistant.config_entries import ConfigEntry
        from custom_components.vwha_phone import PhoneCoordinator
        self.hass = HomeAssistant('/tmp/vwha-ha-entity-test')
        entry = ConfigEntry(
            data={}, discovery_keys=MappingProxyType({}), domain='vwha_phone',
            minor_version=1, options={}, source='user', subentries_data=[],
            title='Test', unique_id='test_phone', version=1,
        )
        self.client = AsyncMock()
        self.client.lock = asyncio.Lock()
        self.entry = entry
        self.coordinator = PhoneCoordinator(self.hass, entry, self.client)
        self.coordinator.async_set_updated_data({'available': True, 'values': {
            'charge_limit_soc': 80, 'target_temperature_c': 23.5,
            'climate_active': False, 'battery_soc': 41, 'odometer_km': 181183,
        }})

    async def asyncTearDown(self):
        await self.hass.async_stop()

    async def test_real_number_entity_has_correct_range_and_readback(self):
        from custom_components.vwha_phone.number import ChargeLimit
        entity = ChargeLimit(self.coordinator)
        self.assertEqual(entity.native_value, 80)
        self.assertEqual((entity.native_min_value, entity.native_max_value, entity.native_step), (50, 100, 10))
        self.assertTrue(entity.available)

    async def test_climate_off_is_available_and_temperature_is_not_lost(self):
        from custom_components.vwha_phone.climate import VehicleClimate
        from homeassistant.components.climate import HVACMode
        entity = VehicleClimate(self.coordinator)
        self.assertEqual(entity.hvac_mode, HVACMode.OFF)
        self.assertEqual(entity.native_target_temperature, 23.5)
        self.assertTrue(entity.available)

    async def test_missing_telemetry_does_not_become_a_zero_or_off(self):
        from custom_components.vwha_phone.climate import VehicleClimate
        from custom_components.vwha_phone.number import ChargeLimit
        self.coordinator.async_set_updated_data({'available': False})
        self.assertIsNone(ChargeLimit(self.coordinator).native_value)
        self.assertFalse(ChargeLimit(self.coordinator).available)
        self.assertIsNone(VehicleClimate(self.coordinator).hvac_mode)

    async def test_config_flow_renders_against_real_ha(self):
        from custom_components.vwha_phone.config_flow import PhoneConfigFlow
        flow = PhoneConfigFlow()
        flow.hass = self.hass
        flow.context = {}
        result = await flow.async_step_user()
        self.assertEqual(result['type'], 'form')
        self.assertEqual(result['step_id'], 'user')

    async def test_polling_defaults_to_thirty_seconds(self):
        self.assertEqual(self.coordinator.update_interval, timedelta(seconds=30))

    async def test_options_validate_range_and_save_interval(self):
        from custom_components.vwha_phone.config_flow import PhoneOptionsFlow
        flow = PhoneOptionsFlow()
        flow.hass = self.hass
        with patch.object(PhoneOptionsFlow, 'config_entry', new_callable=PropertyMock, return_value=self.entry):
            invalid = await flow.async_step_init({'scan_interval': 29})
            self.assertEqual(invalid['type'], 'form')
            self.assertEqual(invalid['errors']['base'], 'invalid_interval')
            saved = await flow.async_step_init({'scan_interval': 90})
            self.assertEqual(saved['type'], 'create_entry')
            self.assertEqual(saved['data']['scan_interval'], 90)

    async def test_successful_read_timestamp_is_not_advanced_by_no_data_or_busy(self):
        self.client.request.return_value = {'available': True, 'values': {'battery_soc': 70}}
        await self.coordinator._async_update_data()
        successful = self.coordinator.last_successful_read
        self.assertIsNotNone(successful)
        self.client.request.return_value = {'available': False, 'reason': 'screen_unreadable'}
        await self.coordinator._async_update_data()
        self.assertEqual(self.coordinator.last_successful_read, successful)
        self.assertFalse(self.coordinator.last_attempt_success)
        attempted = self.coordinator.last_read_attempt
        async with self.client.lock:
            await self.coordinator._async_update_data()
        self.assertEqual(self.coordinator.last_read_attempt, attempted)

    async def test_manual_button_reads_and_updates_timestamp(self):
        from custom_components.vwha_phone.button import ReadNowButton
        from custom_components.vwha_phone.sensor import LastReadSensor
        self.client.request.return_value = {'available': True, 'values': {'battery_soc': 70}}
        button = ReadNowButton(self.coordinator)
        await button.async_press()
        self.client.request.assert_awaited_once_with('/v1/state/full/manual')
        sensor = LastReadSensor(self.coordinator)
        self.assertIsNotNone(sensor.native_value)
        self.assertTrue(sensor.available)
        self.coordinator.async_set_update_error(Exception('offline'))
        self.assertTrue(sensor.available)

    async def test_manual_read_reports_busy_without_claiming_success(self):
        from homeassistant.exceptions import HomeAssistantError
        async with self.client.lock:
            with self.assertRaises(HomeAssistantError):
                await self.coordinator.async_manual_refresh()
        self.client.request.assert_not_awaited()

    async def test_changed_interval_is_applied_to_running_coordinator(self):
        from custom_components.vwha_phone import async_options_updated
        from types import SimpleNamespace
        self.coordinator.async_request_refresh = AsyncMock()
        entry = SimpleNamespace(options={'scan_interval': 75}, runtime_data=self.coordinator)
        await async_options_updated(self.hass, entry)
        self.assertEqual(self.coordinator.update_interval, timedelta(seconds=75))
        self.coordinator.async_request_refresh.assert_awaited_once()
