"""Optional compatibility checks with real Home Assistant entity classes."""
import importlib.util
import unittest
from types import MappingProxyType
from unittest.mock import AsyncMock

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
