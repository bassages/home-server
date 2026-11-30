package nl.homeserver.energy.homeassistant;

import static ch.qos.logback.classic.Level.WARN;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeout;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import ch.qos.logback.classic.spi.LoggingEvent;
import nl.homeserver.CaptureLogging;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;

class HomeAssistantClientTest {

    private MockWebServer server;

    @BeforeEach
    void startServer() throws Exception {
        server = new MockWebServer();
        server.start();
    }

    @AfterEach
    void closeServer() throws Exception {
        server.close();
    }

    @ParameterizedTest
    @ValueSource(ints = {200, 201})
    void givenSuccessThenPostsExactSensorStateAndBearerHeader(final int status) throws Exception {
        // given
        server.enqueue(new MockResponse().setResponseCode(status));
        final HomeAssistantClient client = client("/", Duration.ofSeconds(2));

        // when
        client.upload(List.of(sensor("1234.5670")));

        // then
        final RecordedRequest request = server.takeRequest(1, TimeUnit.SECONDS);
        assertThat(request).isNotNull();
        assertThat(request.getMethod()).isEqualTo("POST");
        assertThat(request.getPath()).isEqualTo("/api/states/sensor.home_server_energy_tariff_1");
        assertThat(request.getHeader("Authorization")).isEqualTo("Bearer secret-token");
        assertThat(request.getHeader("Content-Type")).isEqualTo("application/json");
        JSONAssert.assertEquals("""
                {
                  "state": "1234.5670",
                  "attributes": {
                    "friendly_name": "Electricity tariff 1",
                    "unit_of_measurement": "kWh",
                    "device_class": "energy",
                    "state_class": "total_increasing",
                    "datumtijd": "2026-11-30T16:22:56"
                  }
                }
                """, request.getBody().readString(UTF_8), JSONCompareMode.STRICT);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "/proxy", "/proxy/"})
    void givenBaseUrlWithOptionalPathAndTrailingSlashThenPreservesPath(final String path) throws Exception {
        // given
        server.enqueue(new MockResponse().setResponseCode(200));

        // when
        client(path, Duration.ofSeconds(2)).upload(List.of(sensor("1")));

        // then
        final RecordedRequest request = server.takeRequest(1, TimeUnit.SECONDS);
        assertThat(request).isNotNull();
        assertThat(request.getPath()).isEqualTo(("/".equals(path) ? "" : "/proxy") + "/api/states/sensor.home_server_energy_tariff_1");
    }

    @CaptureLogging(HomeAssistantClient.class)
    @ParameterizedTest
    @ValueSource(ints = {302, 400, 500})
    void givenHttpErrorThenLogsSafelyAndContinuesOtherSensors(final int status,
                                                            final ArgumentCaptor<LoggingEvent> logs) {
        // given
        server.enqueue(new MockResponse().setResponseCode(status).setBody("secret-token"));
        server.enqueue(new MockResponse().setResponseCode(200));

        // when
        client("/", Duration.ofSeconds(2)).upload(List.of(sensor("1"), sensor("2")));

        // then
        assertThat(server.getRequestCount()).isEqualTo(2);
        assertThat(logs.getValue().getLevel()).isEqualTo(WARN);
        assertThat(logs.getValue().getFormattedMessage()).contains("HTTP status: " + status).doesNotContain("secret-token");
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 403})
    void givenAuthenticationErrorThenStopsRoundAndRetriesOnNextUpload(final int status) {
        // given
        server.enqueue(new MockResponse().setResponseCode(status));
        server.enqueue(new MockResponse().setResponseCode(200));
        server.enqueue(new MockResponse().setResponseCode(201));
        final HomeAssistantClient client = client("/", Duration.ofSeconds(2));
        final List<HomeAssistantSensor> sensors = List.of(sensor("1"), sensor("2"));

        // when
        client.upload(sensors);

        // then
        assertThat(server.getRequestCount()).isEqualTo(1);

        // when
        client.upload(sensors);

        // then
        assertThat(server.getRequestCount()).isEqualTo(3);
    }

    @CaptureLogging(HomeAssistantClient.class)
    @Test
    void givenSlowResponseThenTimesOutWithoutTryingRemainingSensors(final ArgumentCaptor<LoggingEvent> logs) {
        // given
        server.enqueue(new MockResponse().setHeadersDelay(1, TimeUnit.SECONDS));
        final HomeAssistantClient client = client("/", Duration.ofMillis(200));

        // when
        assertTimeout(Duration.ofSeconds(2), () -> client.upload(List.of(sensor("1"), sensor("2"))));

        // then
        assertThat(server.getRequestCount()).isLessThanOrEqualTo(1);
        assertThat(logs.getValue().getFormattedMessage()).contains("Failed to upload Home Assistant sensor");
    }

    @CaptureLogging(HomeAssistantClient.class)
    @Test
    void givenUnavailableServerThenConnectionFailureDoesNotEscape(final ArgumentCaptor<LoggingEvent> logs) throws Exception {
        // given
        final HomeAssistantClient client = client("/", Duration.ofMillis(500));
        server.shutdown();

        // when
        assertTimeout(Duration.ofSeconds(2), () -> client.upload(List.of(sensor("1"), sensor("2"))));

        // then
        assertThat(logs.getValue().getFormattedMessage()).contains("Failed to upload Home Assistant sensor");
    }

    private HomeAssistantClient client(final String path, final Duration timeout) {
        return new HomeAssistantClient(new HomeAssistantProperties(
                server.url(path).uri(), "secret-token", timeout));
    }

    private HomeAssistantSensor sensor(final String state) {
        return new HomeAssistantSensor("sensor.home_server_energy_tariff_1", state, Map.of(
                "friendly_name", "Electricity tariff 1",
                "unit_of_measurement", "kWh",
                "device_class", "energy",
                "state_class", "total_increasing",
                "datumtijd", "2026-11-30T16:22:56"
        ));
    }
}
