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
    val visibleInStats: Boolean = true,
    val lastSeenUtc: Long = System.currentTimeMillis(),
    val createdUtc: Long = System.currentTimeMillis(),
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
            val t1 = System.currentTimeMillis()
            val body = executeRequest(
                method = "GET",
                fullUrl = "$base/v1/time",
                bearerToken = bearerToken,
                jsonBody = null,
            )
            val t4 = System.currentTimeMillis()

            val obj = JsonParser.parseString(body).asJsonObject
            val t2 = obj.getLongOrNull("t2_server_recv_ms")
            val t3 = obj.getLongOrNull("t3_server_send_ms")
            if (t2 != null && t3 != null) {
                val offsetMs = ((t2 - t1) + (t3 - t4)) / 2L
                val rtt = ((t4 - t1) - (t3 - t2)).coerceAtLeast(0L)
                val uncertMs = (rtt / 2L).coerceAtLeast(10L)
                TimeSyncResult(
                    serverUtcMs = t3,
                    clockOffsetMs = offsetMs,
                    clockUncertMs = uncertMs,
                )
            } else {
                val serverUtcMs = obj.getLongOrNull("server_utc_ms")
                    ?: obj.getLongOrNull("utc_ms")
                    ?: obj.getLongOrNull("now_utc_ms")
                    ?: t4
                val rtt = (t4 - t1).coerceAtLeast(0L)
                val midpoint = t1 + rtt / 2L
                val offsetMs = serverUtcMs - midpoint
                val uncertMs = (rtt / 2L).coerceAtLeast(50L)
                TimeSyncResult(
                    serverUtcMs = serverUtcMs,
                    clockOffsetMs = offsetMs,
                    clockUncertMs = uncertMs,
                )
            }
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
                addProperty("visible_in_stats", device.visibleInStats)
                addProperty("last_seen_utc", device.lastSeenUtc)
                addProperty("clock_offset_ms", device.clockOffsetMs)
                addProperty("clock_uncert_ms", device.clockUncertMs)
                addProperty("created_utc", device.createdUtc)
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
            val devicesArr = JsonArray()
            val segmentsArr = JsonArray()
            val categoriesArr = JsonArray()
            val overridesArr = JsonArray()
            val prefsArr = JsonArray()
            val privacyArr = JsonArray()
            val focusArr = JsonArray()

            for (item in items) {
                val parsed: JsonElement = try {
                    JsonParser.parseString(item.payloadJson)
                } catch (_: Throwable) {
                    continue
                }
                if (!parsed.isJsonObject) continue
                val obj = parsed.asJsonObject
                val normalizedType = item.entityType.lowercase()
                sanitizeOutboxObject(normalizedType, obj)
                when (normalizedType) {
                    "device" -> devicesArr.add(obj)
                    "activity_segment", "segment" -> segmentsArr.add(obj)
                    "category" -> categoriesArr.add(obj)
                    "app_override" -> overridesArr.add(obj)
                    "ui_preference" -> prefsArr.add(obj)
                    "privacy_rule" -> privacyArr.add(obj)
                    "focus_rule" -> focusArr.add(obj)
                }
            }

            val root = JsonObject().apply {
                addProperty("device_id", deviceId)
                add("devices", devicesArr)
                add("segments", segmentsArr)
                add("categories", categoriesArr)
                add("app_overrides", overridesArr)
                add("ui_preferences", prefsArr)
                add("privacy_rules", privacyArr)
                add("focus_rules", focusArr)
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
                val cursor = respObj.getStringOrNull("latest_cursor")
                    ?: respObj.getStringOrNull("cursor")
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
            ?: return@withContext Result.success(
                PullResult(nextCursor = sinceCursor, hasMore = false, items = emptyList())
            )

        runCatching {
            val numericCursor = sinceCursor.trim().toLongOrNull()?.coerceAtLeast(0L) ?: 0L
            val encodedDevice = URLEncoder.encode(excludeDeviceId, StandardCharsets.UTF_8.name())
            val url = "$base/v1/sync/pull?since_cursor=$numericCursor&exclude_device=$encodedDevice&limit=$limit"

            val body = executeRequest(
                method = "GET",
                fullUrl = url,
                bearerToken = bearerToken,
                jsonBody = null,
            )

            if (body.isBlank()) {
                return@runCatching PullResult(
                    nextCursor = numericCursor.toString(),
                    hasMore = false,
                    items = emptyList(),
                )
            }

            val obj = JsonParser.parseString(body).asJsonObject
            val nextCursor = obj.getStringOrNull("cursor")
                ?: obj.getStringOrNull("next_cursor")
                ?: numericCursor.toString()

            val parsedItems = ArrayList<SyncItemWire>()

            // Canonical sqrn-sync-server grouped SyncDeltaPayload arrays
            fun collectGroup(arrayKey: String, entityType: String, vararg idKeys: String) {
                val groupArr = obj.getAsJsonArray(arrayKey) ?: return
                for (el in groupArr) {
                    if (!el.isJsonObject) continue
                    val itemObj = el.asJsonObject
                    val entityId = idKeys.firstNotNullOfOrNull { itemObj.getStringOrNull(it) } ?: ""
                    parsedItems.add(
                        SyncItemWire(
                            entityType = entityType,
                            entityId = entityId,
                            payloadJson = gson.toJson(itemObj),
                        )
                    )
                }
            }

            collectGroup("devices", "device", "device_id", "deviceId")
            collectGroup("categories", "category", "category_id", "categoryId")
            collectGroup("app_overrides", "app_override", "app_id", "appId")
            collectGroup("ui_preferences", "ui_preference", "key")
            collectGroup("privacy_rules", "privacy_rule", "rule_id", "ruleId")
            collectGroup("focus_rules", "focus_rule", "rule_id", "ruleId")
            collectGroup("segments", "activity_segment", "segment_id", "segmentId")

            // Fallback generic items/changes array if talking to another compatible server
            val legacyArr = obj.getAsJsonArray("items") ?: obj.getAsJsonArray("changes")
            if (legacyArr != null) {
                for (el in legacyArr) {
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

            val hasMore = obj.getBooleanOrNull("has_more") ?: (parsedItems.size >= limit)

            PullResult(
                nextCursor = nextCursor,
                hasMore = hasMore,
                items = parsedItems,
            )
        }
    }

    private fun sanitizeOutboxObject(entityType: String, obj: JsonObject) {
        when (entityType) {
            "activity_segment", "segment" -> {
                if (!obj.has("confidence_flags") || obj.get("confidence_flags").isJsonNull) {
                    obj.addProperty("confidence_flags", 2)
                }
                if (!obj.has("is_mirror_hint") || obj.get("is_mirror_hint").isJsonNull) {
                    obj.addProperty("is_mirror_hint", false)
                }
                if (!obj.has("confidence_score") || obj.get("confidence_score").isJsonNull) {
                    obj.addProperty("confidence_score", 1.0)
                }
                if (!obj.has("activity_state") || obj.get("activity_state").isJsonNull) {
                    obj.addProperty("activity_state", "active")
                }
                if (!obj.has("privacy_mode") || obj.get("privacy_mode").isJsonNull) {
                    obj.addProperty("privacy_mode", "visible")
                }
                if (!obj.has("source_kind") || obj.get("source_kind").isJsonNull) {
                    obj.addProperty("source_kind", "android_usage_events")
                }
            }

            "device" -> {
                val now = System.currentTimeMillis()
                if (!obj.has("last_seen_utc")) {
                    val v = obj.getLongOrNull("last_seen_utc_ms") ?: now
                    obj.addProperty("last_seen_utc", v)
                }
                if (!obj.has("created_utc")) {
                    val v = obj.getLongOrNull("created_utc_ms") ?: now
                    obj.addProperty("created_utc", v)
                }
                if (!obj.has("visible_in_stats")) {
                    obj.addProperty("visible_in_stats", true)
                }
            }

            "focus_rule" -> {
                if (!obj.has("target_apps")) {
                    val raw = obj.getStringOrNull("target_apps_json") ?: "[]"
                    val parsed = runCatching { JsonParser.parseString(raw) }
                        .getOrNull()
                        ?.takeIf { it.isJsonArray }
                        ?: JsonArray()
                    obj.add("target_apps", parsed)
                    obj.remove("target_apps_json")
                }
                if (!obj.has("condition")) {
                    val raw = obj.getStringOrNull("condition_json")
                        ?: """{"type":"daily_limit","max_minutes":60}"""
                    val parsed = runCatching { JsonParser.parseString(raw) }
                        .getOrNull()
                        ?.takeIf { it.isJsonObject }
                        ?: JsonParser.parseString("""{"type":"daily_limit","max_minutes":60}""")
                    obj.add("condition", parsed)
                    obj.remove("condition_json")
                }
            }

            "privacy_rule" -> {
                if (!obj.has("schedule") && obj.has("schedule_json")) {
                    val raw = obj.getStringOrNull("schedule_json")
                    if (!raw.isNullOrBlank()) {
                        runCatching { JsonParser.parseString(raw) }
                            .getOrNull()
                            ?.takeIf { it.isJsonObject }
                            ?.let { obj.add("schedule", it) }
                    }
                    obj.remove("schedule_json")
                }
                if (!obj.has("mask_title_only")) {
                    obj.addProperty("mask_title_only", false)
                }
            }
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
