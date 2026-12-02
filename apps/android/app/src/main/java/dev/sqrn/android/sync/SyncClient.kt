package dev.sqrn.android.sync

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

data class TimeSyncResult(
    val serverUtcMs: Long,
    val clockOffsetMs: Long,
    val clockUncertMs: Long,
)

data class DeviceRegisterPayload(
    val deviceId: String,
    val name: String,
    val platform: String,
    val osVersion: String,
    val appVersion: String,
    val clockOffsetMs: Long,
    val clockUncertMs: Long,
)

data class SyncItemWire(
    val entityType: String,
    val entityId: String,
    val payloadJson: String,
)

data class PushResult(
    val accepted: Int,
    val serverCursor: String?,
)

data class PullResult(
    val nextCursor: String?,
    val hasMore: Boolean,
    val items: List<SyncItemWire>,
)

class SyncClient(
    private val gson: Gson = Gson(),
) {
    private fun normalizeBaseUrl(serverUrl: String): String? {
        val trimmed = serverUrl.trim().trimEnd('/')
        if (trimmed.isEmpty()) return null
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) return null
        return trimmed
    }

    suspend fun fetchServerTime(
        serverUrl: String,
        bearerToken: String,
    ): Result<TimeSyncResult> = withContext(Dispatchers.IO) {
        val base = normalizeBaseUrl(serverUrl)
            ?: return@withContext Result.failure(IllegalStateException("Sync server URL is blank"))

        runCatching {
            val t0 = System.currentTimeMillis()
            val body = executeRequest(
                method = "GET",
                fullUrl = "$base/v1/time",
                bearerToken = bearerToken,
                jsonBody = null,
            )
            val t3 = System.currentTimeMillis()

            val obj = JsonParser.parseString(body).asJsonObject
            val serverUtcMs = obj.getLongOrNull("server_utc_ms")
                ?: obj.getLongOrNull("utc_ms")
                ?: obj.getLongOrNull("now_utc_ms")
                ?: t3
            val rtt = (t3 - t0).coerceAtLeast(0L)
            val midpoint = t0 + rtt / 2L
            val offsetMs = serverUtcMs - midpoint
            val uncertMs = (rtt / 2L).coerceAtLeast(50L)

            TimeSyncResult(
                serverUtcMs = serverUtcMs,
                clockOffsetMs = offsetMs,
                clockUncertMs = uncertMs,
            )
        }
    }

    suspend fun registerDevice(
        serverUrl: String,
        bearerToken: String,
        device: DeviceRegisterPayload,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val base = normalizeBaseUrl(serverUrl)
            ?: return@withContext Result.success(Unit)

        runCatching {
            val payload = JsonObject().apply {
                addProperty("device_id", device.deviceId)
                addProperty("name", device.name)
                addProperty("platform", device.platform)
                addProperty("os_version", device.osVersion)
                addProperty("app_version", device.appVersion)
                addProperty("clock_offset_ms", device.clockOffsetMs)
                addProperty("clock_uncert_ms", device.clockUncertMs)
            }
            executeRequest(
                method = "POST",
                fullUrl = "$base/v1/devices/register",
                bearerToken = bearerToken,
                jsonBody = gson.toJson(payload),
            )
            Unit
        }
    }

    suspend fun pushOutbox(
        serverUrl: String,
        bearerToken: String,
        deviceId: String,
        items: List<SyncItemWire>,
    ): Result<PushResult> = withContext(Dispatchers.IO) {
        val base = normalizeBaseUrl(serverUrl)
            ?: return@withContext Result.success(PushResult(accepted = 0, serverCursor = null))
        if (items.isEmpty()) {
            return@withContext Result.success(PushResult(accepted = 0, serverCursor = null))
        }

        runCatching {
            val root = JsonObject().apply {
                addProperty("device_id", deviceId)
                val arr = JsonArray()
                for (item in items) {
                    val itemObj = JsonObject().apply {
                        addProperty("entity_type", item.entityType)
                        addProperty("entity_id", item.entityId)
                        val parsedPayload: JsonElement = try {
                            JsonParser.parseString(item.payloadJson)
                        } catch (_: Throwable) {
                            JsonObject()
                        }
                        add("payload", parsedPayload)
                    }
                    arr.add(itemObj)
                }
                add("items", arr)
            }

            val body = executeRequest(
                method = "POST",
                fullUrl = "$base/v1/sync/push",
                bearerToken = bearerToken,
                jsonBody = gson.toJson(root),
            )

            if (body.isBlank()) {
                PushResult(accepted = items.size, serverCursor = null)
            } else {
                val respObj = JsonParser.parseString(body).asJsonObject
                val accepted = respObj.getIntOrNull("accepted") ?: items.size
                val cursor = respObj.getStringOrNull("cursor")
                    ?: respObj.getStringOrNull("next_cursor")
                PushResult(accepted = accepted, serverCursor = cursor)
            }
        }
    }

    suspend fun pullChanges(
        serverUrl: String,
        bearerToken: String,
        sinceCursor: String,
        excludeDeviceId: String,
        limit: Int = 500,
    ): Result<PullResult> = withContext(Dispatchers.IO) {
        val base = normalizeBaseUrl(serverUrl)
            ?: return@withContext Result.success(PullResult(nextCursor = sinceCursor, hasMore = false, items = emptyList()))

        runCatching {
            val encodedCursor = URLEncoder.encode(sinceCursor, StandardCharsets.UTF_8.name())
            val encodedDevice = URLEncoder.encode(excludeDeviceId, StandardCharsets.UTF_8.name())
            val url = "$base/v1/sync/pull?since_cursor=$encodedCursor&exclude_device=$encodedDevice&limit=$limit"

            val body = executeRequest(
                method = "GET",
                fullUrl = url,
                bearerToken = bearerToken,
                jsonBody = null,
            )

            if (body.isBlank()) {
                return@runCatching PullResult(nextCursor = sinceCursor, hasMore = false, items = emptyList())
            }

            val obj = JsonParser.parseString(body).asJsonObject
            val nextCursor = obj.getStringOrNull("next_cursor")
                ?: obj.getStringOrNull("cursor")
                ?: sinceCursor
            val hasMore = obj.getBooleanOrNull("has_more") ?: false
            val arr = obj.getAsJsonArray("items")
                ?: obj.getAsJsonArray("changes")

            val parsedItems = ArrayList<SyncItemWire>()
            if (arr != null) {
                for (el in arr) {
                    if (!el.isJsonObject) continue
                    val itemObj = el.asJsonObject
                    val entityType = itemObj.getStringOrNull("entity_type")
                        ?: itemObj.getStringOrNull("entityType")
                        ?: continue
                    val entityId = itemObj.getStringOrNull("entity_id")
                        ?: itemObj.getStringOrNull("entityId")
                        ?: continue
                    val payloadEl = itemObj.get("payload") ?: itemObj
                    parsedItems.add(
                        SyncItemWire(
                            entityType = entityType,
                            entityId = entityId,
                            payloadJson = gson.toJson(payloadEl),
                        )
                    )
                }
            }

            PullResult(
                nextCursor = nextCursor,
                hasMore = hasMore,
                items = parsedItems,
            )
        }
    }

    private fun executeRequest(
        method: String,
        fullUrl: String,
        bearerToken: String,
        jsonBody: String?,
    ): String {
        val conn = (URI.create(fullUrl).toURL().openConnection() as HttpURLConnection)
        try {
            conn.requestMethod = method
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.useCaches = false
            conn.setRequestProperty("Accept", "application/json")
            if (bearerToken.isNotBlank()) {
                conn.setRequestProperty("Authorization", "Bearer ${bearerToken.trim()}")
            }
            if (jsonBody != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                OutputStreamWriter(conn.outputStream, StandardCharsets.UTF_8).use { writer ->
                    writer.write(jsonBody)
                    writer.flush()
                }
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = if (stream != null) {
                BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).use { it.readText() }
            } else {
                ""
            }

            if (code !in 200..299) {
                val snippet = text.take(240).ifBlank { conn.responseMessage ?: "HTTP $code" }
                throw IOException("HTTP $code: $snippet")
            }
            return text
        } finally {
            conn.disconnect()
        }
    }

    private fun JsonObject.getLongOrNull(key: String): Long? {
        val el = get(key) ?: return null
        if (el.isJsonNull) return null
        return runCatching { el.asLong }.getOrNull()
    }

    private fun JsonObject.getIntOrNull(key: String): Int? {
        val el = get(key) ?: return null
        if (el.isJsonNull) return null
        return runCatching { el.asInt }.getOrNull()
    }

    private fun JsonObject.getBooleanOrNull(key: String): Boolean? {
        val el = get(key) ?: return null
        if (el.isJsonNull) return null
        return runCatching { el.asBoolean }.getOrNull()
    }

    private fun JsonObject.getStringOrNull(key: String): String? {
        val el = get(key) ?: return null
        if (el.isJsonNull) return null
        return runCatching { el.asString }.getOrNull()
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 8_000
        private const val READ_TIMEOUT_MS = 12_000
    }
}
