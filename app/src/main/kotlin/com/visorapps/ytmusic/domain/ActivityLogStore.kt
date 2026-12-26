package com.visorapps.ytmusic.domain

import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class LogSeverity {
    INFO,
    SUCCESS,
    WARNING,
    ERROR,
}

data class ActivityLogEntry(
    val id: Long,
    val timestamp: String,
    val source: String,
    val message: String,
    val severity: LogSeverity = LogSeverity.INFO,
)

/**
 * Thread-safe, capped in-memory activity log exposed to the UI.
 * Never record OAuth tokens, refresh tokens, client secrets, API keys, or hardware serials.
 */
class ActivityLogStore {
    private val nextId = AtomicLong(1L)
    private val _entries = MutableStateFlow<List<ActivityLogEntry>>(emptyList())
    val entries: StateFlow<List<ActivityLogEntry>> = _entries.asStateFlow()

    fun record(
        source: String,
        message: String,
        severity: LogSeverity = LogSeverity.INFO,
    ) {
        val entry = ActivityLogEntry(
            id = nextId.getAndIncrement(),
            timestamp = LocalTime.now().format(TIME_FORMATTER),
            source = source,
            message = message,
            severity = severity,
        )
        _entries.update { current ->
            buildList(minOf(current.size + 1, MAX_ENTRIES)) {
                add(entry)
                addAll(current.take(MAX_ENTRIES - 1))
            }
        }
    }

    fun clear() {
        _entries.value = emptyList()
    }

    private companion object {
        const val MAX_ENTRIES = 150
        val TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
    }
}
