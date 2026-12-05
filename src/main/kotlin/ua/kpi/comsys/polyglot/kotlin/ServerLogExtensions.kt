package ua.kpi.comsys.polyglot.kotlin

import ua.kpi.comsys.polyglot.java.JavaServerLogRepository
import ua.kpi.comsys.polyglot.java.LogAnalysisReport

// Top-level функції цього файлу компілюються у статичні методи класу ServerLogExtensionsKt.
// З Java: ServerLogExtensionsKt.clusterBadge(repo), ServerLogExtensionsKt.hasErrors(report).

fun JavaServerLogRepository.clusterBadge(): String = "=== CLUSTER: ${getClusterRegion()} ==="

/**
 * Чи знайдено в звіті хоча б одну помилку.
 *
 * Без `@get:JvmName` Java бачила б цей getter як `getHasErrors(report)`.
 */
@get:JvmName("hasErrors")
val LogAnalysisReport.hasErrors: Boolean
    get() = totalErrors() > 0
