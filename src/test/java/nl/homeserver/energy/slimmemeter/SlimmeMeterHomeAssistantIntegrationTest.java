package nl.homeserver.energy.slimmemeter;

import nl.homeserver.energy.homeassistant.HomeAssistantConfiguration;
import nl.homeserver.energy.homeassistant.HomeAssistantUploader;
import nl.homeserver.energy.meterreading.MeterstandRepository;
import nl.homeserver.energy.meterreading.MeterstandService;
import nl.homeserver.energy.meterreading.MostResentMeterstandOpDagService;
import nl.homeserver.energy.opgenomenvermogen.OpgenomenVermogenRepository;
import nl.homeserver.energy.opgenomenvermogen.OpgenomenVermogenService;
import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static java.util.Map.entry;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.skyscreamer.jsonassert.JSONAssert.assertEquals;
import static org.skyscreamer.jsonassert.JSONCompareMode.LENIENT;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@DirtiesContext
@WebMvcTest(controllers = SlimmeMeterController.class, properties = {
        "home-server.home-assistant.enabled=true",
        "home-server.home-assistant.access-token=integration-test-token",
        "home-server.home-assistant.request-timeout=2s"
})
@AutoConfigureMockMvc(addFilters = false)
@Import({HomeAssistantConfiguration.class, MeterstandService.class, OpgenomenVermogenService.class})
class SlimmeMeterHomeAssistantIntegrationTest {

    private static final MockWebServer HOME_ASSISTANT = new MockWebServer();
    private static final Map<String, String> PAYLOADS = new ConcurrentHashMap<>();
    private static final Map<String, String> AUTHORIZATION = new ConcurrentHashMap<>();

    @Autowired
    MockMvc mockMvc;
    @MockitoBean
    MeterstandRepository meterstandRepository;
    @MockitoBean
    MostResentMeterstandOpDagService mostResentMeterstandOpDagService;
    @MockitoBean
    SimpMessagingTemplate messagingTemplate;
    @MockitoBean
    OpgenomenVermogenRepository opgenomenVermogenRepository;

    @BeforeEach
    void saveReadings() {
        when(meterstandRepository.save(any())).thenAnswer(returnsFirstArg());
        when(opgenomenVermogenRepository.save(any())).thenAnswer(returnsFirstArg());
    }

    @DynamicPropertySource
    static void homeAssistantUrl(final DynamicPropertyRegistry registry) throws IOException {
        HOME_ASSISTANT.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(final RecordedRequest request) {
                PAYLOADS.put(request.getPath(), request.getBody().readUtf8());
                AUTHORIZATION.put(request.getPath(), request.getHeader("Authorization"));
                return new MockResponse().setResponseCode(200);
            }
        });
        HOME_ASSISTANT.start();
        registry.add("home-server.home-assistant.base-url", () -> HOME_ASSISTANT.url("/").toString());
    }

    @AfterAll
    static void closeHomeAssistant(@Autowired final HomeAssistantUploader uploader) throws IOException {
        uploader.close();
        HOME_ASSISTANT.close();
    }

    @Test
    void whenReadingsArriveThenMeterstandAndPowerAreUploadedWithoutStorageThrottling() throws Exception {
        // given
        postReading("2026-11-30T16:22:56", "12345.6789");
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            assertEquals("""
                    {"state":"12345.679","attributes":{"datumtijd":"2026-11-30T16:22:56"}}
                    """, PAYLOADS.get("/api/states/sensor.home_server_energy_tariff_1"), LENIENT);
            assertEquals("""
                    {"attributes":{"datumtijd":"2026-11-30T16:22:56"}}
                    """, PAYLOADS.get("/api/states/sensor.home_server_current_l3"), LENIENT);
        });
        assertThat(HOME_ASSISTANT.getRequestCount()).isEqualTo(14);

        // when
        postReading("2026-11-30T16:22:57", "12345.9999");

        // then
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            assertThat(PAYLOADS).containsOnlyKeys(
                    "/api/states/sensor.home_server_energy_tariff_1",
                    "/api/states/sensor.home_server_energy_tariff_2",
                    "/api/states/sensor.home_server_electricity_tariff",
                    "/api/states/sensor.home_server_gas_total",
                    "/api/states/sensor.home_server_power_total",
                    "/api/states/sensor.home_server_power_l1",
                    "/api/states/sensor.home_server_power_l2",
                    "/api/states/sensor.home_server_power_l3",
                    "/api/states/sensor.home_server_voltage_l1",
                    "/api/states/sensor.home_server_voltage_l2",
                    "/api/states/sensor.home_server_voltage_l3",
                    "/api/states/sensor.home_server_current_l1",
                    "/api/states/sensor.home_server_current_l2",
                    "/api/states/sensor.home_server_current_l3");
            assertEquals("""
                    {
                      "state": "12346.000",
                      "attributes": {
                        "datumtijd": "2026-11-30T16:22:57",
                        "meterIdentificatieStroom": "ELECTRICITY"
                      }
                    }
                    """, PAYLOADS.get("/api/states/sensor.home_server_energy_tariff_1"), LENIENT);
            for (final Map.Entry<String, String> expected : Map.ofEntries(
                    entry("energy_tariff_2", "23456.789"), entry("gas_total", "3456.789"), entry("electricity_tariff", "2"),
                    entry("power_total", "1234"), entry("power_l1", "400"), entry("power_l2", "410"), entry("power_l3", "424"),
                    entry("voltage_l1", "229"), entry("voltage_l2", "230"), entry("voltage_l3", "231"),
                    entry("current_l1", "1"), entry("current_l2", "2"), entry("current_l3", "3")
            ).entrySet()) {
                assertEquals("""
                                {"state":"%s","attributes":{"datumtijd":"2026-11-30T16:22:57"}}
                                """.formatted(expected.getValue()),
                        PAYLOADS.get("/api/states/sensor.home_server_" + expected.getKey()), LENIENT);
            }
            assertThat(PAYLOADS.values()).allSatisfy(payload ->
                    assertThat(payload).doesNotContain("tekstBericht", "langeStroomStoringen", "power_returned"));
            assertThat(AUTHORIZATION.values()).containsOnly("Bearer integration-test-token");
        });

        verify(meterstandRepository, times(1)).save(any());
        verify(opgenomenVermogenRepository, times(1)).save(any());
        assertThat(HOME_ASSISTANT.getRequestCount()).isEqualTo(28);

        // when
        postReading("2026-11-30T16:23:06", "12346.1234");

        // then
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertEquals("""
                {"state":"12346.123","attributes":{"datumtijd":"2026-11-30T16:23:06"}}
                """, PAYLOADS.get("/api/states/sensor.home_server_energy_tariff_1"), LENIENT));
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertEquals("""
                {"attributes":{"datumtijd":"2026-11-30T16:23:06"}}
                """, PAYLOADS.get("/api/states/sensor.home_server_current_l3"), LENIENT));
        assertThat(HOME_ASSISTANT.getRequestCount()).isEqualTo(42);
        verify(meterstandRepository, times(2)).save(any());
        verify(opgenomenVermogenRepository, times(2)).save(any());
    }

    private void postReading(final String dateTime, final String tariff1) throws Exception {
        mockMvc.perform(post("/api/slimmemeter").with(user("home-assistant-test"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {
                          "datumtijd": "%s",
                          "stroomOpgenomenVermogenInWatt": 1234,
                          "stroomTarief1": %s,
                          "stroomTarief2": 23456.7890,
                          "stroomTariefIndicator": 2,
                          "gas": 3456.7891,
                          "meterIdentificatieStroom": "ELECTRICITY",
                          "meterIdentificatieGas": "GAS",
                          "directGeleverdVermogenL1InWatt": 400,
                          "directGeleverdVermogenL2InWatt": 410,
                          "directGeleverdVermogenL3InWatt": 424,
                          "directTeruggeleverdVermogenL1InWatt": 0,
                          "directTeruggeleverdVermogenL2InWatt": 10,
                          "directTeruggeleverdVermogenL3InWatt": 20,
                          "voltageL1": 229,
                          "voltageL2": 230,
                          "voltageL3": 231,
                          "instantaneousCurrentL1Ampere": 1,
                          "instantaneousCurrentL2Ampere": 2,
                          "instantaneousCurrentL3Ampere": 3,
                          "aantalStroomStoringenInAlleFases": 4,
                          "aantalLangeStroomStoringenInAlleFases": 5,
                          "aantalSpanningsDippenInFaseL1": 6,
                          "aantalSpanningsDippenInFaseL2": 7,
                          "aantalSpanningsDippenInFaseL3": 8,
                          "tekstBericht": "Complete incoming message",
                          "tekstBerichtCodes": "123",
                          "langeStroomStoringen": [{
                            "datumtijdEinde": "2026-11-29T12:30:00",
                            "duurVanStoringInSeconden": 123
                          }]
                        }
                        """.formatted(dateTime, tariff1)))
                .andExpect(status().isCreated());
    }
}
