package dev.sqrn.android.widget

import android.content.Context
import androidx.core.content.edit
import dev.sqrn.android.data.model.GroupBy

data class DonutWidgetStyle(
    val groupBy: GroupBy = DonutWidgetPrefs.DEFAULT_GROUP_BY,
    val opacity: Float = DonutWidgetPrefs.DEFAULT_OPACITY,
    val bgColorHex: String = DonutWidgetPrefs.DEFAULT_BG_HEX,
    val autoContrast: Boolean = DonutWidgetPrefs.DEFAULT_AUTO_CONTRAST,
)

object DonutWidgetPrefs {
    private const val PREFS_NAME = "sqrn_donut_widget_prefs"
    private const val KEY_GROUP_BY_PREFIX = "group_by_"
    private const val KEY_OPACITY_PREFIX = "opacity_"
    private const val KEY_BG_HEX_PREFIX = "bg_hex_"
    private const val KEY_AUTO_CONTRAST_PREFIX = "auto_contrast_"

    val DEFAULT_GROUP_BY = GroupBy.CATEGORY
    const val DEFAULT_OPACITY = 0.88f
    const val DEFAULT_BG_HEX = "#13151B"
    const val DEFAULT_AUTO_CONTRAST = true

    fun load(context: Context, appWidgetId: Int): DonutWidgetStyle {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val groupByWire = prefs.getString(KEY_GROUP_BY_PREFIX + appWidgetId, DEFAULT_GROUP_BY.wire)
        val groupBy = GroupBy.fromWire(groupByWire)
        val opacity = prefs.getFloat(KEY_OPACITY_PREFIX + appWidgetId, DEFAULT_OPACITY)
            .coerceIn(0f, 1f)
        val rawHex = prefs.getString(KEY_BG_HEX_PREFIX + appWidgetId, DEFAULT_BG_HEX)
            ?: DEFAULT_BG_HEX
        val autoContrast = prefs.getBoolean(
            KEY_AUTO_CONTRAST_PREFIX + appWidgetId,
            DEFAULT_AUTO_CONTRAST,
        )
        return DonutWidgetStyle(
            groupBy = groupBy,
            opacity = opacity,
            bgColorHex = Top3WidgetPrefs.normalizeHex(rawHex, DEFAULT_BG_HEX),
            autoContrast = autoContrast,
        )
    }

    fun save(context: Context, appWidgetId: Int, style: DonutWidgetStyle) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit {
            putString(KEY_GROUP_BY_PREFIX + appWidgetId, style.groupBy.wire)
            putFloat(KEY_OPACITY_PREFIX + appWidgetId, style.opacity.coerceIn(0f, 1f))
            putString(
                KEY_BG_HEX_PREFIX + appWidgetId,
                Top3WidgetPrefs.normalizeHex(style.bgColorHex, DEFAULT_BG_HEX),
            )
            putBoolean(KEY_AUTO_CONTRAST_PREFIX + appWidgetId, style.autoContrast)
        }
    }

    fun delete(context: Context, appWidgetId: Int) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit {
            remove(KEY_GROUP_BY_PREFIX + appWidgetId)
            remove(KEY_OPACITY_PREFIX + appWidgetId)
            remove(KEY_BG_HEX_PREFIX + appWidgetId)
            remove(KEY_AUTO_CONTRAST_PREFIX + appWidgetId)
        }
    }
}
