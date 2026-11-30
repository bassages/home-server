package nl.homeserver.energy.slimmemeter;

import static java.math.RoundingMode.HALF_UP;

import java.time.Duration;
import java.time.LocalDateTime;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import nl.homeserver.config.Paths;
import nl.homeserver.energy.StroomTariefIndicator;
import nl.homeserver.energy.homeassistant.HomeAssistantUploader;
import nl.homeserver.energy.meterreading.Meterstand;
import nl.homeserver.energy.meterreading.MeterstandService;
import nl.homeserver.energy.opgenomenvermogen.OpgenomenVermogen;
import nl.homeserver.energy.opgenomenvermogen.OpgenomenVermogenService;
import org.apache.commons.lang3.builder.RecursiveToStringStyle;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Nullable;

@Slf4j
@RestController
@RequestMapping(Paths.API + "/slimmemeter")
@RequiredArgsConstructor
class SlimmeMeterController {

    private static final int MIN_METER_READING_STORAGE_INTERVAL_SECONDS = 10;
    static final String TOPIC_METERSTAND = "/topic/meterstand";

    private final OpgenomenVermogenService opgenomenVermogenService;
    private final MeterstandService meterstandService;
    private final ObjectProvider<HomeAssistantUploader> homeAssistantUploaderProvider;

    private LocalDateTime lastTimeMeterReadingWasSaved = null;

    private static final int GAS_SCALE = 3;
    private static final int ELECTRICITY_SCALE = 3;

    private final SimpMessagingTemplate messagingTemplate;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public void save(final @RequestBody DsmrReading dsmrReading) {
        if (log.isInfoEnabled()) {
            log.info(dsmrReading.toString(), new RecursiveToStringStyle());
        }

        final OpgenomenVermogen opgenomenVermogen = mapToOpgenomenVermogen(dsmrReading);
        final Meterstand meterstand = mapToMeterStand(dsmrReading);

        messagingTemplate.convertAndSend(TOPIC_METERSTAND, meterstand);
        uploadToHomeAssistant(meterstand, opgenomenVermogen);

        if (itIsTimeToStoreNewMeterReading(dsmrReading)) {
            lastTimeMeterReadingWasSaved = dsmrReading.getDatumtijd();

            opgenomenVermogenService.save(opgenomenVermogen);
            meterstandService.save(meterstand);
        } else {
            log.debug("Not saving meter reading because it is too soon after the last one. Last saved: {}, current: {}", lastTimeMeterReadingWasSaved, dsmrReading.getDatumtijd());
        }
    }

    private boolean itIsTimeToStoreNewMeterReading(final DsmrReading dsmrReading) {
        return lastTimeMeterReadingWasSaved == null || Duration.between(lastTimeMeterReadingWasSaved, dsmrReading.getDatumtijd()).getSeconds() >= MIN_METER_READING_STORAGE_INTERVAL_SECONDS;
    }

    private void uploadToHomeAssistant(final Meterstand meterstand, final OpgenomenVermogen opgenomenVermogen) {
        final HomeAssistantUploader uploader = homeAssistantUploaderProvider.getIfAvailable();
        if (uploader != null) {
            uploader.accept(meterstand, opgenomenVermogen);
        }
    }

    public Meterstand mapToMeterStand(final DsmrReading dsmrReading) {
        final Meterstand meterstand = new Meterstand();
        meterstand.setDateTime(dsmrReading.getDatumtijd());
        meterstand.setStroomTariefIndicator(StroomTariefIndicator.byId(dsmrReading.getStroomTariefIndicator().shortValue()));
        meterstand.setGas(dsmrReading.getGas().setScale(GAS_SCALE, HALF_UP));
        meterstand.setStroomTarief1(dsmrReading.getStroomTarief1().setScale(ELECTRICITY_SCALE, HALF_UP));
        meterstand.setStroomTarief2(dsmrReading.getStroomTarief2().setScale(ELECTRICITY_SCALE, HALF_UP));
        meterstand.setMeterIdElectricity(dsmrReading.getMeterIdentificatieStroom());
        meterstand.setMeterIdGas(dsmrReading.getMeterIdentificatieGas());
        return meterstand;
    }

    private OpgenomenVermogen mapToOpgenomenVermogen(final DsmrReading dsmrReading) {
        final OpgenomenVermogen opgenomenVermogen = new OpgenomenVermogen();
        opgenomenVermogen.setDatumtijd(dsmrReading.getDatumtijd());
        opgenomenVermogen.setActivePowerTotalInWatts(dsmrReading.getStroomOpgenomenVermogenInWatt());
        opgenomenVermogen.setActivePowerL1InWatts(defaultIfNull(dsmrReading.getDirectGeleverdVermogenL1InWatt()));
        opgenomenVermogen.setActivePowerL2InWatts(defaultIfNull(dsmrReading.getDirectGeleverdVermogenL2InWatt()));
        opgenomenVermogen.setActivePowerL3InWatts(defaultIfNull(dsmrReading.getDirectGeleverdVermogenL3InWatt()));
        opgenomenVermogen.setVoltageL1(dsmrReading.getVoltageL1());
        opgenomenVermogen.setVoltageL2(dsmrReading.getVoltageL2());
        opgenomenVermogen.setVoltageL3(dsmrReading.getVoltageL3());
        opgenomenVermogen.setInstantaneousCurrentL1Ampere(dsmrReading.getInstantaneousCurrentL1Ampere());
        opgenomenVermogen.setInstantaneousCurrentL2Ampere(dsmrReading.getInstantaneousCurrentL2Ampere());
        opgenomenVermogen.setInstantaneousCurrentL3Ampere(dsmrReading.getInstantaneousCurrentL3Ampere());
        opgenomenVermogen.setTariefIndicator(StroomTariefIndicator.byId(dsmrReading.getStroomTariefIndicator().shortValue()));
        return opgenomenVermogen;
    }

    private int defaultIfNull(@Nullable final Integer activePowerInWatts) {
        return activePowerInWatts == null ? 0 : activePowerInWatts;
    }
}
