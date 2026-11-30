package nl.homeserver.energy.homeassistant;

import java.util.Map;

record HomeAssistantSensor(String entityId, String state, Map<String, Object> attributes) {

    HomeAssistantSensor {
        attributes = Map.copyOf(attributes);
    }

    StatePayload payload() {
        return new StatePayload(state, attributes);
    }

    record StatePayload(String state, Map<String, Object> attributes) {
    }
}
