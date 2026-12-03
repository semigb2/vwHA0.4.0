"""Screen readings; absent values remain unavailable."""
from homeassistant.components.sensor import SensorEntity
from homeassistant.const import EntityCategory
from .entity import PhoneEntity

READINGS = [
    ('battery_soc', 'Akumulator', '%', 'battery', 'measurement'),
    ('electric_range_km', 'Zasięg elektryczny', 'km', 'distance', 'measurement'),
    ('odometer_km', 'Przebieg', 'km', 'distance', 'total_increasing'),
    ('charging_remaining_minutes', 'Pozostały czas ładowania', 'min', 'duration', None),
    ('charging_power_kw', 'Moc ładowania', 'kW', 'power', 'measurement'),
    ('charging_rate_kmh', 'Przyrost zasięgu', 'km/h', 'speed', 'measurement'),
    ('charging', 'Ładowanie', None, None, None),
    ('locked', 'Zamki', None, None, None),
]


async def async_setup_entry(hass, entry, async_add_entities):
    async_add_entities([*(PhoneSensor(entry.runtime_data, reading) for reading in READINGS),
                        LastReadSensor(entry.runtime_data)])


class PhoneSensor(PhoneEntity, SensorEntity):
    def __init__(self, coordinator, reading):
        key, name, unit, device_class, state_class = reading
        super().__init__(coordinator, key, name)
        self._attr_native_unit_of_measurement = unit
        self._attr_device_class = device_class
        self._attr_state_class = state_class

    @property
    def native_value(self):
        if self.key == 'charging' and self.value is not None:
            return 'w toku' if self.value else 'wyłączone'
        if self.key == 'locked' and self.value is not None:
            return 'zablokowane' if self.value else 'odblokowane'
        return self.value


class LastReadSensor(PhoneEntity, SensorEntity):
    _attr_device_class = 'timestamp'
    _attr_entity_category = EntityCategory.DIAGNOSTIC

    def __init__(self, coordinator):
        super().__init__(coordinator, 'last_successful_read', 'Ostatni udany odczyt')

    @property
    def native_value(self):
        return self.coordinator.last_successful_read

    @property
    def available(self):
        # Keep the historical timestamp visible while the phone is offline.
        return self.native_value is not None

    @property
    def extra_state_attributes(self):
        attempted = self.coordinator.last_read_attempt
        return {
            'ostatnia_proba': attempted.isoformat() if attempted else None,
            'ostatnia_proba_udana': self.coordinator.last_attempt_success,
            'interwal_sekundy': self.coordinator.update_interval.total_seconds(),
        }
