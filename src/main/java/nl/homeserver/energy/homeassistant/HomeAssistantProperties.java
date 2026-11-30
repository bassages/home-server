package nl.homeserver.energy.homeassistant;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.net.URI;
import java.time.Duration;

@ConfigurationProperties("home-server.home-assistant")
record HomeAssistantProperties(URI baseUrl, String accessToken, @DefaultValue("5s") Duration requestTimeout) {
}
