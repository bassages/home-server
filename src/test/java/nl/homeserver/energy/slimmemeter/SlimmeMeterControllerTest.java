package nl.homeserver.energy.slimmemeter;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.LoggingEvent;
import nl.homeserver.CaptureLogging;
import nl.homeserver.energy.StroomTariefIndicator;
import nl.homeserver.energy.homeassistant.HomeAssistantUploader;
import nl.homeserver.energy.meterreading.Meterstand;
import nl.homeserver.energy.meterreading.MeterstandService;
import nl.homeserver.energy.opgenomenvermogen.OpgenomenVermogen;
import nl.homeserver.energy.opgenomenvermogen.OpgenomenVermogenService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Month;
import java.util.List;

import static java.math.BigDecimal.TEN;
import static nl.homeserver.energy.StroomTariefIndicator.NORMAAL;
import static nl.homeserver.energy.slimmemeter.SlimmeMeterController.TOPIC_METERSTAND;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SlimmeMeterControllerTest {

    @InjectMocks
    SlimmeMeterController slimmeMeterController;

    @Mock
    OpgenomenVermogenService opgenomenVermogenService;
    @Mock
    MeterstandService meterstandService;
    @Mock
    ObjectProvider<HomeAssistantUploader> homeAssistantUploaderProvider;
    @Mock
    HomeAssistantUploader homeAssistantUploader;
    @Mock
    SimpMessagingTemplate messagingTemplate;

    @Captor
    ArgumentCaptor<Meterstand> meterstandCaptor;
    @Captor
    ArgumentCaptor<OpgenomenVermogen> opgenomenVermogenCaptor;

    @Test
    void whenSaveThenMeterstandAndOpgenomenVermogenSaved() {
        // given
        final DsmrReading dsmrReading = new DsmrReading();
        final LocalDateTime dateTime = LocalDate.of(2016, Month.NOVEMBER, 12).atTime(14, 18);
        dsmrReading.setDatumtijd(dateTime);
        final StroomTariefIndicator stroomTariefIndicator = NORMAAL;
        dsmrReading.setStroomTariefIndicator((int) stroomTariefIndicator.getId());
        dsmrReading.setGas(new BigDecimal("201.876234"));
        dsmrReading.setStroomTarief1(new BigDecimal("352.907511"));
        dsmrReading.setStroomTarief2(new BigDecimal("2341.234345"));
        dsmrReading.setStroomOpgenomenVermogenInWatt(424);
        dsmrReading.setDirectGeleverdVermogenL1InWatt(101);
        dsmrReading.setDirectGeleverdVermogenL2InWatt(202);
        dsmrReading.setDirectGeleverdVermogenL3InWatt(121);
        dsmrReading.setAantalSpanningsDippenInFaseL1(100);
        dsmrReading.setAantalSpanningsDippenInFaseL2(200);
        dsmrReading.setAantalStroomStoringenInAlleFases(300);
        dsmrReading.setAantalSpanningsDippenInFaseL1(80);
        dsmrReading.setAantalSpanningsDippenInFaseL2(132);
        dsmrReading.setTekstBericht("Hello Kitty");
        dsmrReading.setTekstBerichtCodes("HK");
        dsmrReading.setMeterIdentificatieGas("METER_ID_GAS");
        dsmrReading.setMeterIdentificatieStroom("METER_ID_ELEC");
        dsmrReading.setAantalLangeStroomStoringenInAlleFases(431);

        final LangeStroomStoring langeStroomStoring = new LangeStroomStoring();
        langeStroomStoring.setDatumtijdEinde(LocalDateTime.now());
        langeStroomStoring.setDuurVanStoringInSeconden(120L);
        dsmrReading.setLangeStroomStoringen(List.of(langeStroomStoring));

        // when
        slimmeMeterController.save(dsmrReading);

        // then
        verify(meterstandService).save(meterstandCaptor.capture());
        final Meterstand savedMeterstand = meterstandCaptor.getValue();
        assertThat(savedMeterstand.getDateTime()).isEqualTo(dateTime);
        assertThat(savedMeterstand.getGas()).isEqualTo(new BigDecimal("201.876"));
        assertThat(savedMeterstand.getStroomTariefIndicator()).isEqualTo(stroomTariefIndicator);
        assertThat(savedMeterstand.getStroomTarief1()).isEqualTo(new BigDecimal("352.908"));
        assertThat(savedMeterstand.getStroomTarief2()).isEqualTo(new BigDecimal("2341.234"));
        assertThat(savedMeterstand.getMeterIdElectricity()).isEqualTo("METER_ID_ELEC");
        assertThat(savedMeterstand.getMeterIdGas()).isEqualTo("METER_ID_GAS");

        verify(opgenomenVermogenService).save(opgenomenVermogenCaptor.capture());
        assertThat(opgenomenVermogenCaptor.getValue().getDatumtijd()).isEqualTo(dateTime);
        assertThat(opgenomenVermogenCaptor.getValue().getActivePowerTotalInWatts()).isEqualTo(dsmrReading.getStroomOpgenomenVermogenInWatt());
        assertThat(opgenomenVermogenCaptor.getValue().getActivePowerL1InWatts()).isEqualTo(101);
        assertThat(opgenomenVermogenCaptor.getValue().getActivePowerL2InWatts()).isEqualTo(202);
        assertThat(opgenomenVermogenCaptor.getValue().getActivePowerL3InWatts()).isEqualTo(121);
        assertThat(opgenomenVermogenCaptor.getValue().getTariefIndicator()).isEqualTo(stroomTariefIndicator);
        verify(messagingTemplate).convertAndSend(eq(TOPIC_METERSTAND), same(savedMeterstand));
        verifyNoInteractions(homeAssistantUploader);
    }

    @Test
    void whenSaveTwiceWithinTenSecondsThenBothForwardedButOnlyFirstSaved() {
        // given
        final LocalDateTime firstReadingTime = LocalDate.of(2016, Month.NOVEMBER, 12).atTime(14, 18);
        final DsmrReading firstDsmrReading = createBasicDsmrReading(firstReadingTime);

        final LocalDateTime secondReadingTime = firstReadingTime.plusSeconds(9);
        final DsmrReading secondDsmrReading = createBasicDsmrReading(secondReadingTime);
        when(homeAssistantUploaderProvider.getIfAvailable()).thenReturn(homeAssistantUploader);

        // when
        slimmeMeterController.save(firstDsmrReading);
        slimmeMeterController.save(secondDsmrReading);

        // then
        verify(homeAssistantUploader, times(2)).accept(meterstandCaptor.capture(), opgenomenVermogenCaptor.capture());
        assertThat(meterstandCaptor.getAllValues()).extracting(Meterstand::getDateTime)
                .containsExactly(firstReadingTime, secondReadingTime);
        assertThat(opgenomenVermogenCaptor.getAllValues()).extracting(OpgenomenVermogen::getDatumtijd)
                .containsExactly(firstReadingTime, secondReadingTime);
        assertThat(meterstandCaptor.getAllValues()).allSatisfy(meterstand -> {
            assertThat(meterstand.getMeterIdElectricity()).isEqualTo("METER_ID_ELEC");
            assertThat(meterstand.getMeterIdGas()).isEqualTo("METER_ID_GAS");
            verify(messagingTemplate).convertAndSend(eq(TOPIC_METERSTAND), same(meterstand));
        });
        verify(meterstandService).save(same(meterstandCaptor.getAllValues().getFirst()));
        verify(opgenomenVermogenService).save(same(opgenomenVermogenCaptor.getAllValues().getFirst()));
        verifyNoMoreInteractions(meterstandService, opgenomenVermogenService, messagingTemplate);
    }

    @Test
    void whenSaveTwiceTenSecondsApartThenBothReadingsSaved() {
        // given
        final LocalDateTime firstReadingTime = LocalDateTime.of(2026, 11, 30, 18, 12);
        final LocalDateTime secondReadingTime = firstReadingTime.plusSeconds(10);
        final DsmrReading firstReading = createBasicDsmrReading(firstReadingTime);
        final DsmrReading secondReading = createBasicDsmrReading(secondReadingTime);

        // when
        slimmeMeterController.save(firstReading);
        slimmeMeterController.save(secondReading);

        // then
        verify(meterstandService, times(2)).save(meterstandCaptor.capture());
        verify(opgenomenVermogenService, times(2)).save(opgenomenVermogenCaptor.capture());
        assertThat(meterstandCaptor.getAllValues()).extracting(Meterstand::getDateTime)
                .containsExactly(firstReadingTime, secondReadingTime);
        assertThat(opgenomenVermogenCaptor.getAllValues()).extracting(OpgenomenVermogen::getDatumtijd)
                .containsExactly(firstReadingTime, secondReadingTime);
    }

    @Test
    void givenHomeAssistantEnabledThenMappedReadingsArePublishedAndUploadedBeforeBothSaves() {
        // given
        final DsmrReading reading = createBasicDsmrReading(LocalDateTime.of(2026, 11, 30, 18, 12));
        when(homeAssistantUploaderProvider.getIfAvailable()).thenReturn(homeAssistantUploader);

        // when
        slimmeMeterController.save(reading);

        // then
        final InOrder inOrder = inOrder(messagingTemplate, homeAssistantUploader, opgenomenVermogenService, meterstandService);
        inOrder.verify(messagingTemplate).convertAndSend(eq(TOPIC_METERSTAND), meterstandCaptor.capture());
        inOrder.verify(homeAssistantUploader).accept(same(meterstandCaptor.getValue()), opgenomenVermogenCaptor.capture());
        inOrder.verify(opgenomenVermogenService).save(same(opgenomenVermogenCaptor.getValue()));
        inOrder.verify(meterstandService).save(same(meterstandCaptor.getValue()));
        assertThat(meterstandCaptor.getValue().getDateTime()).isEqualTo(reading.getDatumtijd());
        assertThat(opgenomenVermogenCaptor.getValue().getDatumtijd()).isEqualTo(reading.getDatumtijd());
    }

    @Test
    void givenMeterstandStorageFailsThenLiveReadingsAreStillPublishedAndUploaded() {
        // given
        final DsmrReading reading = createBasicDsmrReading(LocalDateTime.of(2026, 11, 30, 18, 12));
        final DataIntegrityViolationException failure = new DataIntegrityViolationException("Cannot save meter reading");
        when(meterstandService.save(any())).thenThrow(failure);
        when(homeAssistantUploaderProvider.getIfAvailable()).thenReturn(homeAssistantUploader);

        // when
        final Throwable thrown = catchThrowable(() -> slimmeMeterController.save(reading));

        // then
        assertThat(thrown).isSameAs(failure);
        verify(homeAssistantUploader).accept(meterstandCaptor.capture(), opgenomenVermogenCaptor.capture());
        verify(messagingTemplate).convertAndSend(eq(TOPIC_METERSTAND), same(meterstandCaptor.getValue()));
        verify(opgenomenVermogenService).save(same(opgenomenVermogenCaptor.getValue()));
    }

    @Test
    void givenPowerStorageFailsThenLiveReadingsAreStillPublishedAndUploaded() {
        // given
        final DsmrReading reading = createBasicDsmrReading(LocalDateTime.of(2026, 11, 30, 18, 12));
        final DataIntegrityViolationException failure = new DataIntegrityViolationException("Cannot save power reading");
        when(opgenomenVermogenService.save(any())).thenThrow(failure);
        when(homeAssistantUploaderProvider.getIfAvailable()).thenReturn(homeAssistantUploader);

        // when
        final Throwable thrown = catchThrowable(() -> slimmeMeterController.save(reading));

        // then
        assertThat(thrown).isSameAs(failure);
        verify(homeAssistantUploader).accept(meterstandCaptor.capture(), opgenomenVermogenCaptor.capture());
        verify(messagingTemplate).convertAndSend(eq(TOPIC_METERSTAND), same(meterstandCaptor.getValue()));
        verifyNoInteractions(meterstandService);
    }

    @CaptureLogging(SlimmeMeterController.class)
    @Test
    void whenSaveThenLoggedAtLevelInfo(final ArgumentCaptor<LoggingEvent> loggerEventCaptor) {
        // given
        final LocalDateTime now = LocalDate.of(2016, Month.NOVEMBER, 12).atTime(14, 18);

        final DsmrReading dsmrReading = new DsmrReading();
        dsmrReading.setDatumtijd(now);
        dsmrReading.setStroomTariefIndicator((int) NORMAAL.getId());
        dsmrReading.setGas(TEN);
        dsmrReading.setStroomTarief1(TEN);
        dsmrReading.setStroomTarief2(TEN);

        // when
        slimmeMeterController.save(dsmrReading);

        // then
        final LoggingEvent loggingEvent = loggerEventCaptor.getValue();
        assertThat(loggingEvent.getLevel()).isEqualTo(Level.INFO);
        assertThat(loggingEvent.getFormattedMessage()).startsWith("DsmrReading(");
    }

    DsmrReading createBasicDsmrReading(final LocalDateTime localDateTime) {
        final DsmrReading dsmrReading = new DsmrReading();
        dsmrReading.setDatumtijd(localDateTime);
        dsmrReading.setStroomTariefIndicator((int) NORMAAL.getId());
        dsmrReading.setGas(TEN);
        dsmrReading.setStroomTarief1(TEN);
        dsmrReading.setStroomTarief2(TEN);
        dsmrReading.setMeterIdentificatieGas("METER_ID_GAS");
        dsmrReading.setMeterIdentificatieStroom("METER_ID_ELEC");
        return dsmrReading;
    }
}
