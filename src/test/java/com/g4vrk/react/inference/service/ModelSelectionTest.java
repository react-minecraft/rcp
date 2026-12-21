package com.g4vrk.react.inference.service;

import com.g4vrk.react.inference.model.ModelId;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * A local selection is optional and user-owned, including comments and legacy values.
 */
final class ModelSelectionTest {

    @Test
    void readsWithoutRewritingAndWarnsOnlyAtStartup(
            @TempDir final @NotNull Path directory
    ) throws IOException {

        final AtomicInteger warnings = new AtomicInteger();
        final Logger logger = (Logger) Proxy.newProxyInstance(Logger.class.getClassLoader(), new Class<?>[] {Logger.class}, (proxy, method, args) -> {
            if ("warn".equals(method.getName())) {
                warnings.incrementAndGet();
            }
            return null;
        });
        final Path file = directory.resolve("config.yml");
        assertNull(ConnectionService.selectedModel(directory, logger, true));
        assertFalse(Files.exists(file));
        Files.writeString(file, "other: true\n");
        assertNull(ConnectionService.selectedModel(directory, logger, true));
        for (final ModelId model : ModelId.values()) {
            final String legacy = "# custom\nmodel-id: " + model.family() + "/" + model.modelName() + "\n";
            Files.writeString(file, legacy);
            assertEquals(model, ConnectionService.selectedModel(directory, logger, true));
            assertEquals(model, ConnectionService.selectedModel(directory, logger, false));
            assertEquals(legacy, Files.readString(file));
            Files.writeString(file, "model-id: " + model.identity());
            assertEquals(model, ConnectionService.selectedModel(directory, logger, true));
            assertEquals(1, warnings.getAndSet(0));
        }
        Files.writeString(file, "model-id: unknown");
        assertThrows(IOException.class, () -> ConnectionService.selectedModel(directory, logger, true));

    }

}
