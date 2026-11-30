package nl.homeserver.energy.homeassistant;

import nl.homeserver.energy.StroomTariefIndicator;
import nl.homeserver.energy.meterreading.Meterstand;
import nl.homeserver.energy.opgenomenvermogen.OpgenomenVermogen;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static nl.homeserver.energy.StroomTariefIndicator.NORMAAL;
import static nl.homeserver.energy.meterreading.MeterstandBuilder.aMeterstand;
import static nl.homeserver.energy.opgenomenvermogen.OpgenomenVermogenBuilder.aOpgenomenVermogen;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HomeAssistantReadingMapperTest {

    @Test
    void givenMeterstandAndPowerThenBothAreMappedWithoutDuplicateSensors() {
        // given
        final Meterstand reading = completeReading();
        final OpgenomenVermogen power = completePower();

        // when
        final List<HomeAssistantSensor> sensors = HomeAssistantReadingMapper.map(reading, power);

        // then
        assertThat(sensors).hasSize(14);
        assertThat(sensors).extracting(HomeAssistantSensor::entityId).doesNotHaveDuplicates();
        assertThat(sensors.stream().collect(Collectors.toMap(
                sensor -> sensor.entityId().substring("sensor.home_server_".length()), HomeAssistantSensor::state)))
                .containsAllEntriesOf(Map.of(
                        "power_total", "1234", "power_l1", "400", "power_l2", "410", "power_l3", "424",
                        "voltage_l1", "229", "voltage_l2", "230", "voltage_l3", "231",
                        "current_l1", "0", "current_l2", "2", "current_l3", "3"
                ));
        assertThat(sensor(sensors, "energy_tariff_1").state()).isEqualTo("12345.679");
        assertThat(sensor(sensors, "gas_total").state()).isEqualTo("3456.789");
        assertThat(sensor(sensors, "energy_tariff_1").attributes()).containsEntry("datumtijd", "2026-11-30T16:22:56");
        for (final String suffix : List.of("power_total", "power_l1", "power_l2", "power_l3",
                "voltage_l1", "voltage_l2", "voltage_l3", "current_l1", "current_l2", "current_l3")) {
            assertThat(sensor(sensors, suffix).attributes()).containsAllEntriesOf(Map.of(
                    "datumtijd", "2026-11-30T16:22:57",
                    "meterIdentificatieStroom", "ELECTRICITY",
                    "tariefIndicator", NORMAAL.getId(),
                    "state_class", "measurement"
            ));
        }
        assertThat(sensor(sensors, "power_total").attributes()).containsEntry("unit_of_measurement", "W").containsEntry("device_class", "power");
        assertThat(sensor(sensors, "voltage_l1").attributes()).containsEntry("unit_of_measurement", "V").containsEntry("device_class", "voltage");
        assertThat(sensor(sensors, "current_l1").attributes()).containsEntry("unit_of_measurement", "A").containsEntry("device_class", "current");
    }

    @Test
    void givenPowerWithoutOptionalPhaseMeasurementsThenOnlyAvailableSensorsAreMapped() {
        // given
        final Meterstand reading = completeReading();
        final OpgenomenVermogen power = aOpgenomenVermogen().build();

        // when
        final List<HomeAssistantSensor> sensors = HomeAssistantReadingMapper.map(reading, power);

        // then
        assertThat(sensors).extracting(HomeAssistantSensor::entityId).containsExactlyInAnyOrder(
                "sensor.home_server_energy_tariff_1", "sensor.home_server_energy_tariff_2",
                "sensor.home_server_electricity_tariff", "sensor.home_server_gas_total",
                "sensor.home_server_power_total", "sensor.home_server_power_l1",
                "sensor.home_server_power_l2", "sensor.home_server_power_l3");
        assertThat(sensor(sensors, "power_total").state()).isEqualTo("0");
    }

    @Test
    void givenPowerIsMutatedAfterMappingThenItsSnapshotDoesNotChange() {
        // given
        final OpgenomenVermogen power = completePower();
        final List<HomeAssistantSensor> sensors = HomeAssistantReadingMapper.map(completeReading(), power);

        // when
        power.setActivePowerTotalInWatts(999);
        power.setVoltageL1(999);
        power.setInstantaneousCurrentL1Ampere(999);
        power.setDatumtijd(power.getDatumtijd().plusSeconds(10));

        // then
        assertThat(sensor(sensors, "power_total").state()).isEqualTo("1234");
        assertThat(sensor(sensors, "voltage_l1").state()).isEqualTo("229");
        assertThat(sensor(sensors, "current_l1").state()).isEqualTo("0");
        assertThat(sensor(sensors, "power_total").attributes()).containsEntry("datumtijd", "2026-11-30T16:22:57");
    }

    @Test
    void givenSavedMeterstandThenOnlyItsMeasurementsAndMetadataAreMapped() {
        // given
        final Meterstand reading = completeReading();

        // when
        final List<HomeAssistantSensor> sensors = HomeAssistantReadingMapper.map(reading);

        // then
        assertThat(sensors).hasSize(4);
        assertThat(sensors).extracting(HomeAssistantSensor::entityId).doesNotHaveDuplicates();
        assertThat(sensors.stream().collect(Collectors.toMap(
                sensor -> sensor.entityId().substring("sensor.home_server_".length()), HomeAssistantSensor::state)))
                .containsExactlyInAnyOrderEntriesOf(Map.of(
                        "energy_tariff_1", "12345.679",
                        "energy_tariff_2", "23456.789",
                        "electricity_tariff", "2",
                        "gas_total", "3456.789"
                ));
        for (final HomeAssistantSensor sensor : sensors) {
            assertThat(sensor.attributes()).containsEntry("datumtijd", "2026-11-30T16:22:56");
            assertThat(sensor.attributes()).containsKey("friendly_name");
        }
        assertThat(sensor(sensors, "energy_tariff_1").attributes()).containsAllEntriesOf(Map.of(
                "unit_of_measurement", "kWh", "device_class", "energy", "state_class", "total_increasing",
                "meterIdentificatieStroom", "ELECTRICITY"
        ));
        assertThat(sensor(sensors, "gas_total").attributes()).containsAllEntriesOf(Map.of(
                "unit_of_measurement", "m³", "device_class", "gas", "state_class", "total_increasing",
                "meterIdentificatieGas", "GAS"
        )).doesNotContainKey("meterIdentificatieStroom");
        assertThat(sensor(sensors, "electricity_tariff").attributes()).doesNotContainKeys("unit_of_measurement", "device_class", "state_class");
    }

    @Test
    void givenZeroMeterReadingsThenZeroAndDecimalScaleArePreserved() {
        // given
        final Meterstand reading = aMeterstand().build();

        // when
        final List<HomeAssistantSensor> sensors = HomeAssistantReadingMapper.map(reading);

        // then
        assertThat(sensors).hasSize(4);
        assertThat(sensor(sensors, "energy_tariff_1").state()).isEqualTo("0.000");
        assertThat(sensor(sensors, "energy_tariff_2").state()).isEqualTo("0.000");
        assertThat(sensor(sensors, "gas_total").state()).isEqualTo("0.000");
    }

    @ParameterizedTest
    @EnumSource(StroomTariefIndicator.class)
    void givenTariffIndicatorThenItsNumericIdIsForwarded(final StroomTariefIndicator indicator) {
        // given
        final Meterstand reading = aMeterstand().withStroomTariefindicator(indicator).build();

        // when
        final List<HomeAssistantSensor> sensors = HomeAssistantReadingMapper.map(reading);

        // then
        assertThat(sensor(sensors, "electricity_tariff").state())
                .isEqualTo(Short.toString(indicator.getId()));
    }

    @Test
    void givenReadingIsMutatedAfterMappingThenSnapshotDoesNotChange() {
        // given
        final Meterstand reading = completeReading();
        final List<HomeAssistantSensor> sensors = HomeAssistantReadingMapper.map(reading);

        // when
        reading.setStroomTarief1(BigDecimal.valueOf(999));
        reading.setMeterIdElectricity("CHANGED");
        reading.setDateTime(reading.getDateTime().plusSeconds(10));

        // then
        final HomeAssistantSensor electricity = sensor(sensors, "energy_tariff_1");
        assertThat(electricity.state()).isEqualTo("12345.679");
        assertThat(electricity.attributes()).containsEntry("meterIdentificatieStroom", "ELECTRICITY")
                .containsEntry("datumtijd", "2026-11-30T16:22:56");
        assertThatThrownBy(sensors::clear).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> electricity.attributes().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void givenScientificDecimalThenPlainStatePreservesTheValue() {
        // given
        final Meterstand reading = aMeterstand().withStroomTarief1(new BigDecimal("1E+6")).build();

        // when
        final List<HomeAssistantSensor> sensors = HomeAssistantReadingMapper.map(reading);

        // then
        assertThat(sensor(sensors, "energy_tariff_1").state()).isEqualTo("1000000");
    }

    private HomeAssistantSensor sensor(final List<HomeAssistantSensor> sensors, final String suffix) {
        return sensors.stream().filter(sensor -> sensor.entityId().equals("sensor.home_server_" + suffix)).findFirst().orElseThrow();
    }

    private Meterstand completeReading() {
        return aMeterstand().withDateTime(LocalDateTime.of(2026, 11, 30, 16, 22, 56))
                .withStroomTarief1(new BigDecimal("12345.679"))
                .withStroomTarief2(new BigDecimal("23456.789"))
                .withGas(new BigDecimal("3456.789"))
                .withStroomTariefindicator(NORMAAL)
                .withMeterIdentificatieStroom("ELECTRICITY")
                .withMeterIdentificatieGas("GAS")
                .build();
    }

    private OpgenomenVermogen completePower() {
        final OpgenomenVermogen power = aOpgenomenVermogen()
                .withDatumTijd(LocalDateTime.of(2026, 11, 30, 16, 22, 57))
                .withActivePowerTotalInWatts(1234)
                .withActivePowerL1InWatts(400)
                .withActivePowerL2InWatts(410)
                .withActivePowerL3InWatts(424)
                .build();
        power.setVoltageL1(229);
        power.setVoltageL2(230);
        power.setVoltageL3(231);
        power.setInstantaneousCurrentL1Ampere(0);
        power.setInstantaneousCurrentL2Ampere(2);
        power.setInstantaneousCurrentL3Ampere(3);
        return power;
    }
}
