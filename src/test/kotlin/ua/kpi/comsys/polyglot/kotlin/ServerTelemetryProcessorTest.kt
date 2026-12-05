package ua.kpi.comsys.polyglot.kotlin

import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import ua.kpi.comsys.polyglot.java.JavaServerLogRepository
import ua.kpi.comsys.polyglot.java.LogAnalysisReport
import ua.kpi.comsys.polyglot.java.LogChunkRequest

class ServerTelemetryProcessorTest {

    /** Репозиторій, що запам'ятовує, на яких потоках його викликали, і може віддавати власний текст. */
    private class RecordingRepository(
        private val customChunk: String? = null,
    ) : JavaServerLogRepository() {
        val virtualThreadFlags = ConcurrentLinkedQueue<Boolean>()

        override fun fetchLogChunk(serverId: String, chunkIndex: Int): String? {
            virtualThreadFlags.add(Thread.currentThread().isVirtual)
            val original = super.fetchLogChunk(serverId, chunkIndex)
            return customChunk ?: original
        }
    }

    private fun analyze(repository: JavaServerLogRepository, request: LogChunkRequest): LogAnalysisReport =
        ServerTelemetryProcessor(repository).use { processor ->
            runBlocking { processor.analyzeServerLogs(request) }
        }

    @Test
    @Timeout(5)
    fun `counts errors and warnings across all chunks of the range`() {
        val report = analyze(JavaServerLogRepository(), LogChunkRequest("node-01", 0, 5))

        // node-01: у чанку i — i ERROR і 2 WARN -> 0+1+2+3+4+5 = 15 ERROR, 6*2 = 12 WARN
        assertEquals("node-01", report.serverId())
        assertEquals(15, report.totalErrors())
        assertEquals(12, report.totalWarnings())
    }

    @Test
    @Timeout(5)
    fun `missing chunks are treated as empty logs`() {
        // node-02 має лише чанки 0..2; для 3..5 репозиторій повертає null
        val wide = analyze(JavaServerLogRepository(), LogChunkRequest("node-02", 0, 5))
        val exact = analyze(JavaServerLogRepository(), LogChunkRequest("node-02", 0, 2))

        assertEquals(3, wide.totalErrors())
        assertEquals(3, wide.totalWarnings())
        assertEquals(exact.totalErrors(), wide.totalErrors())
        assertEquals(exact.totalWarnings(), wide.totalWarnings())
    }

    @Test
    @Timeout(5)
    fun `unknown server produces an empty report in the suspend API`() {
        val report = analyze(JavaServerLogRepository(), LogChunkRequest("node-99", 0, 3))

        assertEquals(0, report.totalErrors())
        assertEquals(0, report.totalWarnings())
    }

    @Test
    @Timeout(5)
    fun `chunks are read in parallel`() {
        // 10 чанків по 150–250 мс: послідовно це було б щонайменше 1 500 мс
        val report = analyze(JavaServerLogRepository(), LogChunkRequest("node-03", 0, 9))

        assertEquals(10, report.totalWarnings())
        assertTrue(report.durationMs() < 1_000, "expected parallel reads, took ${report.durationMs()} ms")
    }

    @Test
    @Timeout(5)
    fun `repository is called on virtual threads`() {
        val repository = RecordingRepository()
        analyze(repository, LogChunkRequest("node-01", 0, 5))

        assertEquals(6, repository.virtualThreadFlags.size)
        assertTrue(repository.virtualThreadFlags.all { it }, "all calls must run on virtual threads")
    }

    @Test
    @Timeout(5)
    fun `levels are counted as whole words ignoring case`() {
        val repository = RecordingRepository(customChunk = "error ERROR Error ERRORS ERROR: warn WARN WARNING")
        val report = analyze(repository, LogChunkRequest("any", 0, 0))

        assertEquals(3, report.totalErrors())
        assertEquals(2, report.totalWarnings())
    }

    @Test
    @Timeout(5)
    fun `async facade uses default chunk range`() {
        ServerTelemetryProcessor(JavaServerLogRepository()).use { processor ->
            val report = processor.analyzeLogsAsync("node-03").get(3, TimeUnit.SECONDS)

            // за замовчуванням чанки 0..5 -> 6 WARN
            assertEquals(6, report.totalWarnings())
            assertEquals(0, ServerTelemetryProcessor.DEFAULT_START_CHUNK)
            assertEquals(5, ServerTelemetryProcessor.DEFAULT_END_CHUNK)
        }
    }

    @Test
    fun `async facade rejects unknown server with IOException`() {
        ServerTelemetryProcessor(JavaServerLogRepository()).use { processor ->
            val e = assertThrows(IOException::class.java) { processor.analyzeLogsAsync("node-99") }
            assertTrue(e.message!!.contains("EU-WEST-COMSYS"))
        }
    }

    @Test
    fun `async facade validates chunk boundaries through the Java record`() {
        ServerTelemetryProcessor(JavaServerLogRepository()).use { processor ->
            assertThrows(IllegalArgumentException::class.java) { processor.analyzeLogsAsync("node-01", -1, 2) }
            assertThrows(IllegalArgumentException::class.java) { processor.analyzeLogsAsync("node-01", 4, 3) }
        }
    }

    @Test
    @Timeout(5)
    fun `close cancels unfinished async work`() {
        val processor = ServerTelemetryProcessor(JavaServerLogRepository())
        val future = processor.analyzeLogsAsync("node-03", 0, 9)

        processor.close()

        assertTrue(runCatching { future.get(2, TimeUnit.SECONDS) }.isFailure)
        assertTrue(future.isCompletedExceptionally)
    }

    @Test
    fun `extension functions work on Java types`() {
        assertEquals("=== CLUSTER: EU-WEST-COMSYS ===", JavaServerLogRepository().clusterBadge())
        assertTrue(LogAnalysisReport("node-01", 1, 0, 10).hasErrors)
        assertFalse(LogAnalysisReport("node-01", 0, 5, 10).hasErrors)
    }
}
