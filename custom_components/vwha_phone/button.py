"""An explicit read independent of the regular polling interval."""
from homeassistant.components.button import ButtonEntity
from .entity import PhoneEntity


async def async_setup_entry(hass, entry, async_add_entities):
    async_add_entities([ReadNowButton(entry.runtime_data)])


class ReadNowButton(PhoneEntity, ButtonEntity):
    _attr_icon = 'mdi:refresh'

    def __init__(self, coordinator):
        super().__init__(coordinator, 'read_now', 'Odczytaj teraz')

    @property
    def available(self):
        # Permit a manual retry even after a failed automatic read.
        return True

    async def async_press(self):
        await self.coordinator.async_manual_refresh()
