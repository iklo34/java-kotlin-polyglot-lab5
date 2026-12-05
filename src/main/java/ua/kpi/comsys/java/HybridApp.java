package ua.kpi.comsys.java;

import ua.kpi.comsys.polyglot.java.*;
import ua.kpi.comsys.polyglot.kotlin.*;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;

public class HybridApp {

    public static void main(String[] args) {
        System.out.println("=== Java 25 - Kotlin Polyglot Interop Application ===");

        // 1. Java-репозиторій
        var repo = new JavaServerLogRepository();

        // 2. Kotlin extension-функція як статичний метод згенерованого класу *Kt
        String badge = ServerLogExtensionsKt.clusterBadge(repo);
        System.out.println("Extension Result: " + badge);

        // 3. Kotlin-сервіс; AutoCloseable, тому try-with-resources закриває диспатчер віртуальних потоків
        try (var service = new ServerTelemetryProcessor(repo)) {

            // 4. Асинхронний Kotlin-фасад з параметрами за замовчуванням (startChunk = 0, endChunk = 5)
            CompletableFuture<LogAnalysisReport> future = service.analyzeLogsAsync("node-01");
            var result = future.join();
            System.out.println("Processed result: " + result);
            System.out.println("Has errors (@JvmName): " + ServerLogExtensionsKt.hasErrors(result));

            // 5. Явні аргументи через інші перевантаження @JvmOverloads
            System.out.println("node-02, chunks 0..5: " + service.analyzeLogsAsync("node-02").join());
            System.out.println("node-03, chunks 2..9: " + service.analyzeLogsAsync("node-03", 2, 9).join());

            // 6. Checked IOException (@Throws) для незареєстрованого сервера
            try {
                service.analyzeLogsAsync("node-99");
            } catch (IOException e) {
                System.out.println("Expected IOException: " + e.getMessage());
            }

            // 7. Валідація компактного конструктора Java record на кордоні мов
            try {
                service.analyzeLogsAsync("node-01", 5, 1);
            } catch (IllegalArgumentException e) {
                System.out.println("Expected IllegalArgumentException: " + e.getMessage());
            }
        } catch (IOException e) {
            System.err.println("Log analysis failed: " + e.getMessage());
        }

        // 8. Статична фабрика з companion object (@JvmStatic + @JvmOverloads) — без .Companion
        try (var service = ServerTelemetryProcessor.create()) {
            System.out.println("Static factory, default range: " + service.analyzeLogsAsync("node-03").join());
            System.out.println("Default end chunk constant: " + ServerTelemetryProcessor.DEFAULT_END_CHUNK);
        } catch (IOException e) {
            System.err.println("Log analysis failed: " + e.getMessage());
        }
    }
}
