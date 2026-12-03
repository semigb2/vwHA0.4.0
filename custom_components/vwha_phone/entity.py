"""One device shared by the vehicle sensors and controls."""
from homeassistant.helpers.update_coordinator import CoordinatorEntity
from . import DOMAIN


class PhoneEntity(CoordinatorEntity):
    _attr_has_entity_name = True

    def __init__(self, coordinator, key, name):
        super().__init__(coordinator)
        self.key = key
        self._attr_name = name
        self._attr_unique_id = f'{coordinator.entry_id}_{key}'
        self._attr_device_info = {
            'identifiers': {(DOMAIN, coordinator.entry_id)},
            'name': 'Volkswagen przez telefon',
            'manufacturer': 'vwHA',
            'model': 'Lokalny most Android',
        }

    @property
    def value(self):
        return (self.coordinator.data or {}).get('values', {}).get(self.key)

    @property
    def available(self):
        return super().available and bool((self.coordinator.data or {}).get('available')) and self.value is not None

    @property
    def extra_state_attributes(self):
        data = self.coordinator.data or {}
        return {key: data.get(key) for key in ('observed_at', 'vehicle_reported_at', 'partial_read', 'reason', 'recovery')}
