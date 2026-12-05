package ua.kpi.comsys.polyglot.kotlin

import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.future.future
import kotlinx.coroutines.runInterruptible
import ua.kpi.comsys.polyglot.java.JavaServerLogRepository
import ua.kpi.comsys.polyglot.java.LogAnalysisReport
import ua.kpi.comsys.polyglot.java.LogChunkRequest

/**
 * Сервіс паралельного аналізу логів поверх Java-репозиторію.
 *
 * Корутини виконуються на диспатчері поверх віртуальних потоків Java, тому кожне блокуюче
 * читання чанка займає лише свій віртуальний потік. Після використання сервіс потрібно закрити
 * ([close]): це скасовує незавершені задачі й звільняє диспатчер.
 */
class ServerTelemetryProcessor(
    private val repository: JavaServerLogRepository,
) : AutoCloseable {

    @Suppress("PropertyName") // назва зі специфікації завдання
    private val LoomDispatcher: ExecutorCoroutineDispatcher =
        Executors.newVirtualThreadPerTaskExecutor().asCoroutineDispatcher()

    /** Область для асинхронного фасаду: збій одного запиту не скасовує інші (SupervisorJob). */
    private val facadeScope = CoroutineScope(SupervisorJob() + LoomDispatcher + CoroutineName("server-telemetry"))

    /**
     * Паралельно читає всі чанки діапазону запиту й підсумовує кількість ERROR і WARN.
     * Відсутній чанк (`null` з репозиторію) вважається порожнім.
     */
    suspend fun analyzeServerLogs(request: LogChunkRequest): LogAnalysisReport = coroutineScope {
        val startTime = System.currentTimeMillis()

        val chunkCounts: List<Pair<Int, Int>> = (request.startChunk()..request.endChunk())
            .map { index ->
                async(LoomDispatcher) {
                    // fetchLogChunk позначено @Nullable: Kotlin бачить String?, тож без ?: "" код не скомпілюється.
                    // runInterruptible: скасування корутини перериває блокуючий виклик.
                    val chunk: String = runInterruptible {
                        repository.fetchLogChunk(request.serverId(), index)
                    } ?: ""
                    Pair(countOccurrences(chunk, ERROR), countOccurrences(chunk, WARN))
                }
            }
            .awaitAll()

        val totalErrors = chunkCounts.sumOf { (errors, _) -> errors }
        val totalWarnings = chunkCounts.sumOf { (_, warnings) -> warnings }

        LogAnalysisReport(
            request.serverId(),
            totalErrors,
            totalWarnings,
            System.currentTimeMillis() - startTime,
        )
    }

    /**
     * Java-friendly асинхронний фасад над [analyzeServerLogs].
     *
     * Завдяки `@JvmOverloads` Java бачить три перевантаження: `(serverId)`, `(serverId, startChunk)`
     * і `(serverId, startChunk, endChunk)`.
     *
     * @throws IOException якщо сервер не зареєстрований у кластері (checked для Java через `@Throws`)
     * @throws IllegalArgumentException якщо межі чанків некоректні (валідація record [LogChunkRequest])
     */
    @JvmOverloads
    @Throws(IOException::class)
    fun analyzeLogsAsync(
        serverId: String,
        startChunk: Int = DEFAULT_START_CHUNK,
        endChunk: Int = DEFAULT_END_CHUNK,
    ): CompletableFuture<LogAnalysisReport> {
        val request = LogChunkRequest(serverId, startChunk, endChunk)
        if (!repository.isKnownServer(serverId)) {
            throw IOException("Server '$serverId' is not registered in cluster ${repository.getClusterRegion()}")
        }
        return facadeScope.future(LoomDispatcher) { analyzeServerLogs(request) }
    }

    /** Скасовує незавершені асинхронні задачі та закриває диспатчер віртуальних потоків. */
    override fun close() {
        facadeScope.cancel()
        LoomDispatcher.close()
    }

    private fun countOccurrences(text: String, word: String): Int =
        text.split("\\s+".toRegex()).count {
            it.equals(word, ignoreCase = true)
        }

    companion object {
        const val DEFAULT_START_CHUNK = 0
        const val DEFAULT_END_CHUNK = 5

        private const val ERROR = "ERROR"
        private const val WARN = "WARN"

        /**
         * Фабрика, яку Java викликає як статичний метод: `ServerTelemetryProcessor.create(repo)`
         * або `ServerTelemetryProcessor.create()` — без звернення до `.Companion`.
         */
        @JvmStatic
        @JvmOverloads
        fun create(repository: JavaServerLogRepository = JavaServerLogRepository()): ServerTelemetryProcessor =
            ServerTelemetryProcessor(repository)
    }
}
