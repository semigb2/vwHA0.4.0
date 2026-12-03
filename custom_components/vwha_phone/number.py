"""Charge target 50–100%, in ten percentage point steps."""
from homeassistant.components.number import NumberEntity, NumberMode
from .entity import PhoneEntity


async def async_setup_entry(hass, entry, async_add_entities):
    async_add_entities([ChargeLimit(entry.runtime_data)])


class ChargeLimit(PhoneEntity, NumberEntity):
    _attr_native_min_value = 50
    _attr_native_max_value = 100
    _attr_native_step = 10
    _attr_native_unit_of_measurement = '%'
    _attr_mode = NumberMode.SLIDER
    _attr_icon = 'mdi:battery-charging-80'

    def __init__(self, coordinator):
        super().__init__(coordinator, 'charge_limit_soc', 'Ładowanie do')

    @property
    def native_value(self):
        return self.value

    async def async_set_native_value(self, value):
        await self.coordinator.async_control('charge_limit', percent=value)
