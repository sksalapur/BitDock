package com.bitdock.app.data.logs

import android.content.Context
import com.bitdock.app.domain.model.SyncLogEvent
import com.bitdock.app.domain.model.SyncLogEventType
import com.bitdock.app.domain.model.SyncRunLog
import com.bitdock.app.domain.model.SyncStatus
import com.bitdock.app.domain.model.SyncSummary
import com.bitdock.app.domain.repository.SyncLogRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Atomic JSON file-backed sync history store (`filesDir/sync_logs.json`).
 * Zero extra annotation-processor overhead while retaining structured per-run and per-track logs.
 */
@Singleton
class JsonSyncLogRepository @Inject constructor(
    @ApplicationContext private val context: Context
) : SyncLogRepository {

    private val mutex = Mutex()
    private val logFile: File
        get() = File(context.filesDir, LOG_FILE_NAME)

    private val _logs = MutableStateFlow<List<SyncRunLog>>(emptyList())
    override val logs: StateFlow<List<SyncRunLog>> = _logs.asStateFlow()

    init {
        _logs.value = readFromDisk()
    }

    override suspend fun appendLog(log: SyncRunLog) {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val updated = (listOf(log) + _logs.value).take(MAX_STORED_RUNS)
                writeToDisk(updated)
                _logs.value = updated
            }
        }
    }

    override suspend fun clearLogs() {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                runCatching {
                    if (logFile.exists()) logFile.delete()
                }
                _logs.value = emptyList()
            }
        }
    }

    private fun readFromDisk(): List<SyncRunLog> {
        return runCatching {
            val file = logFile
            if (!file.exists() || file.length() <= 0L) return emptyList()
            val array = JSONArray(file.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    parseRunLog(obj)?.let(::add)
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun writeToDisk(runs: List<SyncRunLog>) {
        val array = JSONArray()
        for (run in runs) {
            array.put(serializeRunLog(run))
        }
        val tmp = File(context.filesDir, "$LOG_FILE_NAME.tmp")
        tmp.writeText(array.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(logFile)) {
            tmp.copyTo(logFile, overwrite = true)
            tmp.delete()
        }
    }

    private fun serializeRunLog(run: SyncRunLog): JSONObject {
        val summary = run.summary
        val eventsArray = JSONArray()
        for (event in run.events.take(MAX_EVENTS_PER_RUN)) {
            eventsArray.put(
                JSONObject().apply {
                    put("type", event.type.name)
                    put("playlist", event.playlistName)
                    put("track", event.trackName)
                    put("detail", event.detail)
                    put("ts", event.timestampEpochMs)
                }
            )
        }
        return JSONObject().apply {
            put("id", run.id)
            put(
                "summary",
                JSONObject().apply {
                    put("ts", summary.timestampEpochMs)
                    put("status", summary.status.name)
                    put("copied", summary.copiedCount)
                    put("upgraded", summary.upgradedCount)
                    put("converted", summary.convertedCount)
                    put("skipped", summary.skippedCount)
                    put("deleted", summary.deletedCount)
                    put("failed", summary.failedCount)
                    put("bytes", summary.bytesTransferred)
                    put("durationMs", summary.durationMs)
                    summary.message?.let { put("message", it) }
                }
            )
            put("events", eventsArray)
        }
    }

    private fun parseRunLog(obj: JSONObject): SyncRunLog? {
        val id = obj.optString("id").takeIf { it.isNotBlank() } ?: return null
        val sObj = obj.optJSONObject("summary") ?: return null
        val status = runCatching { SyncStatus.valueOf(sObj.optString("status")) }.getOrNull()
            ?: return null
        val summary = SyncSummary(
            timestampEpochMs = sObj.optLong("ts", 0L),
            status = status,
            copiedCount = sObj.optInt("copied", 0),
            skippedCount = sObj.optInt("skipped", 0),
            deletedCount = sObj.optInt("deleted", 0),
            failedCount = sObj.optInt("failed", 0),
            bytesTransferred = sObj.optLong("bytes", 0L),
            durationMs = sObj.optLong("durationMs", 0L),
            message = sObj.optString("message").takeIf { it.isNotBlank() },
            upgradedCount = sObj.optInt("upgraded", 0),
            convertedCount = sObj.optInt("converted", 0)
        )
        val eventsArray = obj.optJSONArray("events")
        val events = buildList {
            if (eventsArray != null) {
                for (i in 0 until eventsArray.length()) {
                    val eObj = eventsArray.optJSONObject(i) ?: continue
                    val type = runCatching { SyncLogEventType.valueOf(eObj.optString("type")) }
                        .getOrNull() ?: continue
                    add(
                        SyncLogEvent(
                            type = type,
                            playlistName = eObj.optString("playlist"),
                            trackName = eObj.optString("track"),
                            detail = eObj.optString("detail"),
                            timestampEpochMs = eObj.optLong("ts", 0L)
                        )
                    )
                }
            }
        }
        return SyncRunLog(id = id, summary = summary, events = events)
    }

    companion object {
        private const val LOG_FILE_NAME = "sync_logs.json"
        private const val MAX_STORED_RUNS = 100
        private const val MAX_EVENTS_PER_RUN = 500
    }
}
