"""VW climate on/off and target temperature, with app readback."""
from homeassistant.components.climate import ClimateEntity, ClimateEntityFeature, HVACMode
from homeassistant.const import ATTR_TEMPERATURE, UnitOfTemperature
from .entity import PhoneEntity


async def async_setup_entry(hass, entry, async_add_entities):
    async_add_entities([VehicleClimate(entry.runtime_data)])


class VehicleClimate(PhoneEntity, ClimateEntity):
    _attr_hvac_modes = [HVACMode.OFF, HVACMode.AUTO]
    _attr_native_temperature_unit = UnitOfTemperature.CELSIUS
    if not hasattr(ClimateEntity, 'native_target_temperature'):
        _attr_temperature_unit = UnitOfTemperature.CELSIUS
    _attr_min_temp = 16
    _attr_max_temp = 29.5
    _attr_target_temperature_step = 0.5
    _attr_supported_features = ClimateEntityFeature.TARGET_TEMPERATURE | ClimateEntityFeature.TURN_ON | ClimateEntityFeature.TURN_OFF

    def __init__(self, coordinator):
        super().__init__(coordinator, 'climate_active', 'Klimatyzacja')

    @property
    def hvac_mode(self):
        if self.value is None:
            return None
        return HVACMode.AUTO if self.value else HVACMode.OFF

    @property
    def native_target_temperature(self):
        return (self.coordinator.data or {}).get('values', {}).get('target_temperature_c')

    if not hasattr(ClimateEntity, 'native_target_temperature'):
        @property
        def target_temperature(self):
            return self.native_target_temperature

    async def async_set_hvac_mode(self, hvac_mode):
        await self.coordinator.async_control('climate', enabled=hvac_mode != HVACMode.OFF)

    async def async_turn_on(self):
        await self.async_set_hvac_mode(HVACMode.AUTO)

    async def async_turn_off(self):
        await self.async_set_hvac_mode(HVACMode.OFF)

    async def async_set_temperature(self, **kwargs):
        if ATTR_TEMPERATURE in kwargs:
            await self.coordinator.async_control('temperature', temperature_c=kwargs[ATTR_TEMPERATURE])
