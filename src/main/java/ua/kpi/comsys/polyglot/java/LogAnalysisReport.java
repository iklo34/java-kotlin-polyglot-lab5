package ua.kpi.comsys.polyglot.java;

/**
 * Результат аналізу логів сервера.
 */
public record LogAnalysisReport(String serverId, int totalErrors, int totalWarnings, long durationMs) {}
