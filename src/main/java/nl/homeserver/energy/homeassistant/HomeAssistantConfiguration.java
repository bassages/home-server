package nl.homeserver.energy.homeassistant;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "home-server.home-assistant.enabled", havingValue = "true")
@EnableConfigurationProperties(HomeAssistantProperties.class)
public class HomeAssistantConfiguration {

    @Bean
    HomeAssistantClient homeAssistantClient(final HomeAssistantProperties properties) {
        return new HomeAssistantClient(properties);
    }

    @Bean(destroyMethod = "close")
    HomeAssistantUploader homeAssistantUploader(final HomeAssistantClient client) {
        return new HomeAssistantUploader(client);
    }
}
