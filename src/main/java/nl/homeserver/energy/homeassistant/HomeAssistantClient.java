package nl.homeserver.energy.homeassistant;

import lombok.extern.slf4j.Slf4j;
import io.netty.channel.ChannelOption;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeoutException;

import static org.springframework.http.MediaType.APPLICATION_JSON;

@Slf4j
class HomeAssistantClient {

    private final WebClient client;
    private final Duration requestTimeout;

    HomeAssistantClient(final HomeAssistantProperties properties) {
        requestTimeout = properties.requestTimeout();
        final HttpClient httpClient = HttpClient.create()
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, Math.clamp(requestTimeout.toMillis(), 1, Integer.MAX_VALUE))
                .followRedirect(false);
        client = WebClient.builder()
                .baseUrl(properties.baseUrl().toString().replaceAll("/+$", "") + "/api/states/")
                .clientConnector(new ReactorClientHttpConnector(httpClient))
                .defaultHeaders(headers -> headers.setBearerAuth(properties.accessToken()))
                .build();
    }

    void upload(final List<HomeAssistantSensor> sensors) {
        for (final HomeAssistantSensor sensor : sensors) {
            try {
                client.post()
                        .uri(sensor.entityId())
                        .contentType(APPLICATION_JSON)
                        .bodyValue(sensor.payload())
                        .exchangeToMono(response -> {
                            final int status = response.statusCode().value();
                            if (status == 200 || status == 201) {
                                return response.releaseBody();
                            }
                            return response.createException().flatMap(Mono::error);
                        })
                        .timeout(requestTimeout)
                        .onErrorMap(TimeoutException.class, ignored -> new UploadTimeoutException())
                        .block();
            } catch (final WebClientResponseException exception) {
                final int status = exception.getStatusCode().value();
                log.warn("Failed to upload Home Assistant sensor {}. HTTP status: {}", sensor.entityId(), status);
                if (status == 401 || status == 403) {
                    return;
                }
            } catch (final WebClientRequestException | UploadTimeoutException exception) {
                log.warn("Failed to upload Home Assistant sensor {}", sensor.entityId(), exception);
                return;
            }
        }
    }

    private static class UploadTimeoutException extends RuntimeException {
    }
}
