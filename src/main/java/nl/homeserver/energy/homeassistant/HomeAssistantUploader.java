package nl.homeserver.energy.homeassistant;

import lombok.extern.slf4j.Slf4j;
import nl.homeserver.energy.meterreading.Meterstand;
import nl.homeserver.energy.opgenomenvermogen.OpgenomenVermogen;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.scheduling.support.TaskUtils;
import reactor.core.Exceptions;

import javax.annotation.Nullable;
import java.util.List;

@Slf4j
public class HomeAssistantUploader implements AutoCloseable {

    private final HomeAssistantClient client;
    private final ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
    @Nullable
    private List<HomeAssistantSensor> pending;
    private boolean uploading;

    HomeAssistantUploader(final HomeAssistantClient client) {
        this.client = client;
        executor.setThreadNamePrefix("home-assistant-");
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(1);
        executor.setTaskDecorator(task -> TaskUtils.decorateTaskWithErrorHandler(task, this::handleUploadError, false));
        executor.initialize();
    }

    public synchronized void accept(final Meterstand reading, final OpgenomenVermogen power) {
        if (executor.getThreadPoolExecutor().isShutdown()) {
            log.warn("Cannot upload meter reading to Home Assistant because the uploader is shut down");
            return;
        }
        pending = HomeAssistantReadingMapper.map(reading, power);
        startUploadIfNecessary();
    }

    private synchronized void startUploadIfNecessary() {
        if (!executor.getThreadPoolExecutor().isShutdown() && !uploading && pending != null) {
            uploading = true;
            executor.execute(this::uploadPending);
        }
    }

    private void uploadPending() {
        try {
            List<HomeAssistantSensor> snapshot;
            while ((snapshot = nextReading()) != null) {
                client.upload(snapshot);
            }
        } finally {
            synchronized (this) {
                uploading = false;
                startUploadIfNecessary();
            }
        }
    }

    @Nullable
    private synchronized List<HomeAssistantSensor> nextReading() {
        final List<HomeAssistantSensor> snapshot = pending;
        pending = null;
        return snapshot;
    }

    private void handleUploadError(final Throwable error) {
        if (Thread.currentThread().isInterrupted() && Exceptions.unwrap(error) instanceof InterruptedException) {
            log.debug("Home Assistant upload interrupted during shutdown");
        } else {
            log.error("Unexpected error during Home Assistant upload", error);
        }
    }

    @Override
    public synchronized void close() {
        pending = null;
        executor.shutdown();
    }
}
