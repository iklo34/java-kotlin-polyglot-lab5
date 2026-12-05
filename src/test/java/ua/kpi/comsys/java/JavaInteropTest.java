package ua.kpi.comsys.java;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import ua.kpi.comsys.polyglot.java.JavaServerLogRepository;
import ua.kpi.comsys.polyglot.java.LogAnalysisReport;
import ua.kpi.comsys.polyglot.java.LogChunkRequest;
import ua.kpi.comsys.polyglot.kotlin.ServerLogExtensionsKt;
import ua.kpi.comsys.polyglot.kotlin.ServerTelemetryProcessor;

import java.io.IOException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Перевіряє ABI Kotlin-шару з боку Java-клієнта: усі виклики нижче мають компілюватися javac.
 */
class JavaInteropTest {

    @Test
    void extensionFunctionIsStaticMethodOfKtClass() {
        var repo = new JavaServerLogRepository();
        assertEquals("=== CLUSTER: EU-WEST-COMSYS ===", ServerLogExtensionsKt.clusterBadge(repo));
    }

    @Test
    void jvmNameGivesJavaFriendlyGetterName() {
        assertTrue(ServerLogExtensionsKt.hasErrors(new LogAnalysisReport("node-01", 2, 0, 1)));
        assertFalse(ServerLogExtensionsKt.hasErrors(new LogAnalysisReport("node-01", 0, 2, 1)));
    }

    @Test
    @Timeout(10)
    void jvmOverloadsExposeDefaultArguments() throws Exception {
        try (var service = new ServerTelemetryProcessor(new JavaServerLogRepository())) {
            LogAnalysisReport defaults = service.analyzeLogsAsync("node-01").get(3, TimeUnit.SECONDS);
            LogAnalysisReport fromTwo = service.analyzeLogsAsync("node-01", 2).get(3, TimeUnit.SECONDS);
            LogAnalysisReport explicit = service.analyzeLogsAsync("node-01", 0, 5).get(3, TimeUnit.SECONDS);

            assertEquals(explicit.totalErrors(), defaults.totalErrors());
            assertEquals(explicit.totalWarnings(), defaults.totalWarnings());
            assertEquals(2 + 3 + 4 + 5, fromTwo.totalErrors());
        }
    }

    @Test
    @Timeout(5)
    void staticFactoryIsCallableWithoutCompanion() throws Exception {
        try (var withRepo = ServerTelemetryProcessor.create(new JavaServerLogRepository());
             var withDefaults = ServerTelemetryProcessor.create()) {
            assertEquals(3, withRepo.analyzeLogsAsync("node-02").get(3, TimeUnit.SECONDS).totalErrors());
            assertEquals(0, withDefaults.analyzeLogsAsync("node-03").get(3, TimeUnit.SECONDS).totalErrors());
        }
        assertEquals(0, ServerTelemetryProcessor.DEFAULT_START_CHUNK);
        assertEquals(5, ServerTelemetryProcessor.DEFAULT_END_CHUNK);
    }

    @Test
    void facadeDeclaresCheckedIOException() throws NoSuchMethodException {
        Method method = ServerTelemetryProcessor.class.getMethod("analyzeLogsAsync", String.class);
        assertTrue(Arrays.asList(method.getExceptionTypes()).contains(IOException.class));

        try (var service = new ServerTelemetryProcessor(new JavaServerLogRepository())) {
            assertThrows(IOException.class, () -> service.analyzeLogsAsync("node-99"));
        }
    }

    @Test
    void recordsValidateInCompactConstructor() {
        assertThrows(NullPointerException.class, () -> new LogChunkRequest(null, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new LogChunkRequest("node-01", -1, 1));
        assertThrows(IllegalArgumentException.class, () -> new LogChunkRequest("node-01", 3, 2));
        assertEquals(new LogChunkRequest("node-01", 2, 2), new LogChunkRequest("node-01", 2, 2));
    }

    @Test
    @Timeout(5)
    void repositoryReturnsNullForUnknownData() {
        var repo = new JavaServerLogRepository();
        assertNull(repo.fetchLogChunk("node-99", 0));
        assertNull(repo.fetchLogChunk("node-02", 3));
        assertTrue(repo.fetchLogChunk("node-01", 5).contains("ERROR"));
        assertEquals("EU-WEST-COMSYS", repo.getClusterRegion());
    }

    @Test
    void kotlinRejectsNullArgumentsFromJava() {
        try (var service = new ServerTelemetryProcessor(new JavaServerLogRepository())) {
            // Kotlin-параметр типу String (не String?) перевіряється на вході в метод
            assertThrows(NullPointerException.class, () -> service.analyzeLogsAsync(null));
        }
    }
}
