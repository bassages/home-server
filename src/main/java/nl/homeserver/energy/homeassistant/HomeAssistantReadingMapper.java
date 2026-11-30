package nl.homeserver.energy.homeassistant;

import static lombok.AccessLevel.PRIVATE;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;

import lombok.NoArgsConstructor;
import nl.homeserver.energy.meterreading.Meterstand;
import nl.homeserver.energy.opgenomenvermogen.OpgenomenVermogen;

@NoArgsConstructor(access = PRIVATE)
final class HomeAssistantReadingMapper {

    static List<HomeAssistantSensor> map(final Meterstand reading, final OpgenomenVermogen power) {
        final Map<String, Object> metadata = new LinkedHashMap<>();
        put(metadata, "datumtijd", power.getDatumtijd());
        put(metadata, "meterIdentificatieStroom", reading.getMeterIdElectricity());
        put(metadata, "tariefIndicator", power.getTariefIndicator().getId());

        final List<HomeAssistantSensor> sensors = new ArrayList<>(map(reading));
        add(sensors, "power_total", "Power total", power.getActivePowerTotalInWatts(), "W", "power", "measurement", metadata);
        add(sensors, "power_l1", "Power L1", power.getActivePowerL1InWatts(), "W", "power", "measurement", metadata);
        add(sensors, "power_l2", "Power L2", power.getActivePowerL2InWatts(), "W", "power", "measurement", metadata);
        add(sensors, "power_l3", "Power L3", power.getActivePowerL3InWatts(), "W", "power", "measurement", metadata);
        add(sensors, "voltage_l1", "Voltage L1", power.getVoltageL1(), "V", "voltage", "measurement", metadata);
        add(sensors, "voltage_l2", "Voltage L2", power.getVoltageL2(), "V", "voltage", "measurement", metadata);
        add(sensors, "voltage_l3", "Voltage L3", power.getVoltageL3(), "V", "voltage", "measurement", metadata);
        add(sensors, "current_l1", "Current L1", power.getInstantaneousCurrentL1Ampere(), "A", "current", "measurement", metadata);
        add(sensors, "current_l2", "Current L2", power.getInstantaneousCurrentL2Ampere(), "A", "current", "measurement", metadata);
        add(sensors, "current_l3", "Current L3", power.getInstantaneousCurrentL3Ampere(), "A", "current", "measurement", metadata);

        return List.copyOf(sensors);
    }

    static List<HomeAssistantSensor> map(final Meterstand reading) {
        final List<HomeAssistantSensor> sensors = new ArrayList<>();
        final Map<String, Object> electricity = new LinkedHashMap<>();
        put(electricity, "datumtijd", reading.getDateTime());
        put(electricity, "meterIdentificatieStroom", reading.getMeterIdElectricity());

        add(sensors, "energy_tariff_1", "Electricity tariff 1", reading.getStroomTarief1(), "kWh", "energy", "total_increasing", electricity);
        add(sensors, "energy_tariff_2", "Electricity tariff 2", reading.getStroomTarief2(), "kWh", "energy", "total_increasing", electricity);
        add(sensors, "electricity_tariff", "Electricity tariff", reading.getStroomTariefIndicator().getId(), null, null, null, electricity);

        final Map<String, Object> gas = new LinkedHashMap<>();
        put(gas, "datumtijd", reading.getDateTime());
        put(gas, "meterIdentificatieGas", reading.getMeterIdGas());
        add(sensors, "gas_total", "Gas total", reading.getGas(), "m³", "gas", "total_increasing", gas);
        return List.copyOf(sensors);
    }

    private static void add(final List<HomeAssistantSensor> sensors, final String suffix, final String name,
                            @Nullable final Number value, @Nullable final String unit, @Nullable final String deviceClass,
                            @Nullable final String stateClass, final Map<String, Object> metadata) {
        if (value != null) {
            final Map<String, Object> attributes = new LinkedHashMap<>(metadata);
            attributes.put("friendly_name", "Home server " + name);
            put(attributes, "unit_of_measurement", unit);
            put(attributes, "device_class", deviceClass);
            put(attributes, "state_class", stateClass);
            final String state = value instanceof BigDecimal decimal ? decimal.toPlainString() : value.toString();
            sensors.add(new HomeAssistantSensor("sensor.home_server_" + suffix, state, attributes));
        }
    }

    private static void put(final Map<String, Object> attributes, final String name, @Nullable final Object value) {
        if (value != null) {
            attributes.put(name, value instanceof java.time.LocalDateTime ? value.toString() : value);
        }
    }
}
