package ua.kpi.comsys.polyglot.java;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntUnaryOperator;

/**
 * Репозиторій «сирих» логів вузлів кластера з імітацією блокуючого I/O.
 *
 * <p>Під час створення генеруються логи трьох вузлів. Чанк з індексом {@code i}
 * містить кількість рядків ERROR і WARN, задану формулою:
 * <ul>
 *   <li>{@code node-01}: чанки 0–5, у чанку {@code i} — {@code i} ERROR і 2 WARN;</li>
 *   <li>{@code node-02}: чанки 0–2, у чанку {@code i} — 1 ERROR і {@code i} WARN;</li>
 *   <li>{@code node-03}: чанки 0–9, у кожному — 0 ERROR і 1 WARN.</li>
 * </ul>
 * Крім того, кожен чанк містить два рядки INFO.
 */
public class JavaServerLogRepository {

    private static final long MIN_DELAY_MS = 150;
    private static final long MAX_DELAY_MS = 250;
    private static final Instant LOG_EPOCH = Instant.parse("2026-12-01T00:00:00Z");

    private final Map<String, List<String>> chunksByServer;

    public JavaServerLogRepository() {
        this.chunksByServer = Map.of(
                "node-01", generateChunks("node-01", 6, i -> i, i -> 2),
                "node-02", generateChunks("node-02", 3, i -> 1, i -> i),
                "node-03", generateChunks("node-03", 10, i -> 0, i -> 1));
    }

    /**
     * Повертає «сирий» текст чанка логів після імітованої затримки I/O 150–250 мс.
     *
     * @return текст чанка або {@code null}, якщо сервер чи індекс чанка невідомі
     *         (а також якщо потік перервано під час очікування)
     */
    public @Nullable String fetchLogChunk(String serverId, int chunkIndex) {
        Objects.requireNonNull(serverId, "serverId");
        if (!simulateIoDelay()) {
            return null;
        }
        List<String> chunks = chunksByServer.get(serverId);
        if (chunks == null || chunkIndex < 0 || chunkIndex >= chunks.size()) {
            return null;
        }
        return chunks.get(chunkIndex);
    }

    /** Чи зареєстрований сервер у кластері (без затримки I/O). */
    public boolean isKnownServer(String serverId) {
        Objects.requireNonNull(serverId, "serverId");
        return chunksByServer.containsKey(serverId);
    }

    public Set<String> getKnownServers() {
        return chunksByServer.keySet();
    }

    public String getClusterRegion() {
        return "EU-WEST-COMSYS";
    }

    /** @return {@code false}, якщо потік перервано під час очікування */
    private static boolean simulateIoDelay() {
        try {
            Thread.sleep(ThreadLocalRandom.current().nextLong(MIN_DELAY_MS, MAX_DELAY_MS + 1));
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static List<String> generateChunks(String serverId, int chunkCount,
                                               IntUnaryOperator errorsInChunk,
                                               IntUnaryOperator warningsInChunk) {
        List<String> chunks = new ArrayList<>(chunkCount);
        for (int chunk = 0; chunk < chunkCount; chunk++) {
            Instant time = LOG_EPOCH.plusSeconds(chunk * 60L);
            List<String> lines = new ArrayList<>();
            lines.add(line(time, serverId, "INFO", "Heartbeat received from coordinator"));
            for (int e = 0; e < errorsInChunk.applyAsInt(chunk); e++) {
                lines.add(line(time.plusSeconds(1 + e), serverId, "ERROR", "Failed to write replica checkpoint"));
            }
            for (int w = 0; w < warningsInChunk.applyAsInt(chunk); w++) {
                lines.add(line(time.plusSeconds(30 + w), serverId, "WARN", "Response time above threshold"));
            }
            lines.add(line(time.plusSeconds(59), serverId, "INFO", "Chunk rotated"));
            chunks.add(String.join("\n", lines));
        }
        return List.copyOf(chunks);
    }

    private static String line(Instant time, String serverId, String level, String message) {
        return time + " " + serverId + " " + level + " " + message;
    }
}
