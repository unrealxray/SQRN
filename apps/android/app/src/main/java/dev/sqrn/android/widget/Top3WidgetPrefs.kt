package dev.sqrn.android.widget

import android.content.Context
import android.graphics.Color
import androidx.core.content.edit

data class Top3WidgetStyle(
    val opacity: Float = Top3WidgetPrefs.DEFAULT_OPACITY,
    val bgColorHex: String = Top3WidgetPrefs.DEFAULT_BG_HEX,
    val autoContrast: Boolean = Top3WidgetPrefs.DEFAULT_AUTO_CONTRAST,
)

data class WidgetColorPreset(
    val nameEn: String,
    val nameRu: String,
    val hex: String,
)

object Top3WidgetPrefs {
    private const val PREFS_NAME = "sqrn_top3_widget_prefs"
    private const val KEY_OPACITY_PREFIX = "opacity_"
    private const val KEY_BG_HEX_PREFIX = "bg_hex_"
    private const val KEY_AUTO_CONTRAST_PREFIX = "auto_contrast_"

    const val DEFAULT_OPACITY = 0.72f
    const val DEFAULT_BG_HEX = "#13151B"
    const val DEFAULT_AUTO_CONTRAST = true

    val presets: List<WidgetColorPreset> = listOf(
        WidgetColorPreset("Obsidian", "Обсидиан", "#13151B"),
        WidgetColorPreset("Pitch", "Ночь", "#090A0D"),
        WidgetColorPreset("Slate", "Сланец", "#1E2438"),
        WidgetColorPreset("Pine", "Хвоя", "#12241D"),
        WidgetColorPreset("Frost", "Иней", "#F5F5F7"),
        WidgetColorPreset("Iris", "Ирис", "#232042"),
    )

    private val hexRegex = Regex("^#[0-9A-Fa-f]{6}$")

    fun load(context: Context, appWidgetId: Int): Top3WidgetStyle {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val opacity = prefs.getFloat(KEY_OPACITY_PREFIX + appWidgetId, DEFAULT_OPACITY)
            .coerceIn(0f, 1f)
        val rawHex = prefs.getString(KEY_BG_HEX_PREFIX + appWidgetId, DEFAULT_BG_HEX)
            ?: DEFAULT_BG_HEX
        val autoContrast = prefs.getBoolean(
            KEY_AUTO_CONTRAST_PREFIX + appWidgetId,
            DEFAULT_AUTO_CONTRAST,
        )
        return Top3WidgetStyle(
            opacity = opacity,
            bgColorHex = normalizeHex(rawHex),
            autoContrast = autoContrast,
        )
    }

    fun save(context: Context, appWidgetId: Int, style: Top3WidgetStyle) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit {
            putFloat(KEY_OPACITY_PREFIX + appWidgetId, style.opacity.coerceIn(0f, 1f))
            putString(KEY_BG_HEX_PREFIX + appWidgetId, normalizeHex(style.bgColorHex))
            putBoolean(KEY_AUTO_CONTRAST_PREFIX + appWidgetId, style.autoContrast)
        }
    }

    fun delete(context: Context, appWidgetId: Int) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit {
            remove(KEY_OPACITY_PREFIX + appWidgetId)
            remove(KEY_BG_HEX_PREFIX + appWidgetId)
            remove(KEY_AUTO_CONTRAST_PREFIX + appWidgetId)
        }
    }

    fun normalizeHex(raw: String, fallback: String = DEFAULT_BG_HEX): String {
        val trimmed = raw.trim()
        val withHash = if (trimmed.startsWith("#")) trimmed else "#$trimmed"
        return if (hexRegex.matches(withHash)) withHash.uppercase() else fallback
    }

    fun isValidHex(raw: String): Boolean {
        val trimmed = raw.trim()
        val withHash = if (trimmed.startsWith("#")) trimmed else "#$trimmed"
        return hexRegex.matches(withHash)
    }

    fun parseColorSafe(hex: String, fallback: Int = 0xFF13151B.toInt()): Int {
        return try {
            Color.parseColor(normalizeHex(hex))
        } catch (_: IllegalArgumentException) {
            fallback
        }
    }
}
