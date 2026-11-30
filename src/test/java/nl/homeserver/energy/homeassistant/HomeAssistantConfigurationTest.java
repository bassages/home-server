package nl.homeserver.energy.homeassistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.SystemEnvironmentPropertySource;

class HomeAssistantConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(HomeAssistantConfiguration.class);

    @Test
    void givenDisabledIntegrationThenNoCredentialsOrWorkerRequired() {
        // given
        final ApplicationContextRunner runner = contextRunner;

        // when
        runner.run(context -> {
            // then
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(HomeAssistantUploader.class);
            assertThat(context).doesNotHaveBean(HomeAssistantClient.class);
            assertThat(context).doesNotHaveBean(HomeAssistantProperties.class);
        });
    }

    @Test
    void givenCustomRequestTimeoutThenBound() {
        // given
        final ApplicationContextRunner runner = configuredRunner().withPropertyValues(
                "home-server.home-assistant.request-timeout=750ms"
        );

        // when
        runner.run(context -> {
            // then
            assertThat(context).hasNotFailed();
            final HomeAssistantProperties properties = context.getBean(HomeAssistantProperties.class);
            assertThat(properties.requestTimeout()).isEqualTo(Duration.ofMillis(750));
        });
    }

    @Test
    void givenEnvironmentVariablesThenIntegrationCanBeConfiguredWithoutProperties() {
        // given
        final ApplicationContextRunner runner = contextRunner.withInitializer(context -> {
            context.getEnvironment().getPropertySources().addFirst(new SystemEnvironmentPropertySource(
                    "systemEnvironment", Map.of(
                    "HOMESERVER_HOMEASSISTANT_ENABLED", "true",
                    "HOMESERVER_HOMEASSISTANT_BASEURL", "http://localhost:8123",
                    "HOMESERVER_HOMEASSISTANT_ACCESSTOKEN", "environment-token",
                    "HOMESERVER_HOMEASSISTANT_REQUESTTIMEOUT", "1s"
            )));
            ConfigurationPropertySources.attach(context.getEnvironment());
        });

        // when
        runner.run(context -> {
            // then
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(HomeAssistantUploader.class);
            final HomeAssistantProperties properties = context.getBean(HomeAssistantProperties.class);
            assertThat(properties.accessToken()).isEqualTo("environment-token");
            assertThat(properties.requestTimeout()).isEqualTo(Duration.ofSeconds(1));
        });
    }

    @Test
    void givenExplicitlyDisabledIntegrationThenInvalidUnusedSettingsAreIgnored() {
        // given
        final ApplicationContextRunner runner = contextRunner.withPropertyValues(
                "home-server.home-assistant.enabled=false",
                "home-server.home-assistant.base-url=not-a-server",
                "home-server.home-assistant.request-timeout=0s"
        );

        // when
        runner.run(context -> {
            // then
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(HomeAssistantUploader.class);
        });
    }

    private ApplicationContextRunner configuredRunner() {
        return contextRunner.withPropertyValues(
                "home-server.home-assistant.enabled=true",
                "home-server.home-assistant.base-url=http://localhost:8123",
                "home-server.home-assistant.access-token=secret-token"
        );
    }
}
