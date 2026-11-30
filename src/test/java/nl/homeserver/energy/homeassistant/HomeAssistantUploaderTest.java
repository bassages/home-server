package nl.homeserver.energy.homeassistant;

import ch.qos.logback.classic.spi.LoggingEvent;
import nl.homeserver.CaptureLogging;
import nl.homeserver.energy.meterreading.Meterstand;
import nl.homeserver.energy.opgenomenvermogen.OpgenomenVermogen;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static ch.qos.logback.classic.Level.ERROR;
import static ch.qos.logback.classic.Level.WARN;
import static nl.homeserver.energy.meterreading.MeterstandBuilder.aMeterstand;
import static nl.homeserver.energy.opgenomenvermogen.OpgenomenVermogenBuilder.aOpgenomenVermogen;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class HomeAssistantUploaderTest {

    @Mock
    HomeAssistantClient client;
    @Captor
    ArgumentCaptor<List<HomeAssistantSensor>> snapshots;

    @Test
    void givenNoReadingThenNothingIsUploaded() {
        // given
        final HomeAssistantUploader uploader = uploader();

        // when
        uploader.close();

        // then
        verifyNoInteractions(client);
    }

    @Test
    void givenNewReadingThenUploadsOnAWorkerWithoutWaitingOrPeriodicRepeats() {
        // given
        final Thread incomingThread = Thread.currentThread();
        final AtomicReference<Thread> uploadThread = new AtomicReference<>();
        doAnswer(_ -> {
            uploadThread.set(Thread.currentThread());
            return null;
        }).when(client).upload(anyList());

        try (final HomeAssistantUploader uploader = uploader()) {
            // when
            uploader.accept(reading(100), power(1000));

            // then
            await().atMost(Duration.ofSeconds(2)).untilAsserted(() -> {
                verify(client).upload(anyList());
                assertThat(uploadThread.get()).isNotNull().isNotSameAs(incomingThread);
            });
            await().during(Duration.ofMillis(150)).atMost(Duration.ofSeconds(1))
                    .untilAsserted(() -> verify(client, times(1)).upload(anyList()));
        }
    }

    @Test
    void givenReadingIsMutatedAfterAcceptingThenTheReceivedSnapshotIsUploaded() {
        // given
        final Meterstand reading = reading(200);
        final OpgenomenVermogen power = power(2000);
        try (final HomeAssistantUploader uploader = uploader()) {
            // when
            uploader.accept(reading, power);
            reading.setStroomTarief1(BigDecimal.valueOf(300));
            power.setActivePowerTotalInWatts(3000);

            // then
            await().atMost(Duration.ofSeconds(2)).untilAsserted(() -> verify(client).upload(anyList()));
            verify(client).upload(snapshots.capture());
            assertThat(snapshots.getValue().getFirst().state()).isEqualTo("200");
            assertThat(snapshots.getValue()).filteredOn(sensor -> sensor.entityId().equals("sensor.home_server_power_total"))
                    .extracting(HomeAssistantSensor::state).containsExactly("2000");
        }
    }

    @Test
    void givenNewReadingWithUnchangedCountersThenItIsUploadedAgain() {
        // given
        try (final HomeAssistantUploader uploader = uploader()) {
            uploader.accept(reading(100), power(1000));
            await().atMost(Duration.ofSeconds(2)).untilAsserted(() -> verify(client).upload(anyList()));

            // when
            uploader.accept(reading(100), power(1000));

            // then
            await().atMost(Duration.ofSeconds(2)).untilAsserted(() -> verify(client, times(2)).upload(anyList()));
            verify(client, times(2)).upload(snapshots.capture());
            assertThat(snapshots.getAllValues()).extracting(snapshot -> snapshot.getFirst().state())
                    .containsExactly("100", "100");
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void givenUploadInProgressThenOnlyLatestPendingReadingIsSentWithoutOverlap(final boolean firstUploadFails) throws Exception {
        // given
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicInteger uploads = new AtomicInteger();
        doAnswer(_ -> {
            if (uploads.incrementAndGet() == 1) {
                entered.countDown();
                assertThat(release.await(3, TimeUnit.SECONDS)).isTrue();
                if (firstUploadFails) {
                    throw new IllegalStateException("First upload failed");
                }
            }
            return null;
        }).when(client).upload(anyList());

        try (final HomeAssistantUploader uploader = uploader()) {
            uploader.accept(reading(100), power(1000));
            assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();
            try {
                // when
                uploader.accept(reading(200), power(2000));
                final Meterstand latest = reading(300);
                final OpgenomenVermogen latestPower = power(3000);
                uploader.accept(latest, latestPower);
                latest.setStroomTarief1(BigDecimal.valueOf(400));
                latestPower.setActivePowerTotalInWatts(4000);

                // then
                await().during(Duration.ofMillis(120)).atMost(Duration.ofSeconds(1))
                        .untilAsserted(() -> assertThat(uploads.get()).isEqualTo(1));
            } finally {
                release.countDown();
            }
            await().atMost(Duration.ofSeconds(2)).untilAsserted(() -> verify(client, times(2)).upload(anyList()));
            verify(client, times(2)).upload(snapshots.capture());
            assertThat(snapshots.getAllValues()).extracting(snapshot -> snapshot.getFirst().state())
                    .containsExactly("100", "300");
            assertThat(snapshots.getAllValues()).allSatisfy(snapshot -> assertThat(snapshot).hasSize(8));
            assertThat(snapshots.getAllValues().getLast()).filteredOn(sensor -> sensor.entityId().equals("sensor.home_server_power_total"))
                    .extracting(HomeAssistantSensor::state).containsExactly("3000");
        }
    }

    @CaptureLogging(HomeAssistantUploader.class)
    @Test
    void givenFailedUploadThenNextReadingTriggersAnotherAttempt(final ArgumentCaptor<LoggingEvent> logs) {
        // given
        doThrow(new IllegalStateException("First upload failed")).doNothing().when(client).upload(anyList());
        try (final HomeAssistantUploader uploader = uploader()) {
            uploader.accept(reading(100), power(1000));
            await().atMost(Duration.ofSeconds(2)).untilAsserted(() -> assertThat(logs.getAllValues()).hasSize(1));

            // when
            uploader.accept(reading(200), power(2000));

            // then
            await().atMost(Duration.ofSeconds(2)).untilAsserted(() -> verify(client, times(2)).upload(anyList()));
            verify(client, times(2)).upload(snapshots.capture());
            assertThat(snapshots.getAllValues()).extracting(snapshot -> snapshot.getFirst().state())
                    .containsExactly("100", "200");
            assertThat(logs.getValue().getLevel()).isEqualTo(ERROR);
        }
    }

    @CaptureLogging(HomeAssistantUploader.class)
    @Test
    void givenUploaderIsClosedThenNewReadingsAreRejectedWithAWarning(final ArgumentCaptor<LoggingEvent> logs) {
        // given
        final HomeAssistantUploader uploader = uploader();

        // when
        uploader.close();
        uploader.accept(reading(100), power(1000));

        // then
        verifyNoInteractions(client);
        assertThat(logs.getValue().getLevel()).isEqualTo(WARN);
        assertThat(logs.getValue().getFormattedMessage()).contains("uploader is shut down");
    }

    private HomeAssistantUploader uploader() {
        return new HomeAssistantUploader(client);
    }

    private Meterstand reading(final int kilowattHours) {
        return aMeterstand().withStroomTarief1(BigDecimal.valueOf(kilowattHours)).build();
    }

    private OpgenomenVermogen power(final int watts) {
        return aOpgenomenVermogen().withActivePowerTotalInWatts(watts).build();
    }
}
