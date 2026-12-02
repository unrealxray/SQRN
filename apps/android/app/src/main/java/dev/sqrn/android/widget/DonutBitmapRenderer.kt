package dev.sqrn.android.widget

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import dev.sqrn.android.data.model.DayStats
import dev.sqrn.android.data.model.DonutSlice
import dev.sqrn.android.data.model.GroupBy
import dev.sqrn.android.data.model.Language
import dev.sqrn.android.data.model.ThemePreference
import dev.sqrn.android.data.model.UiPreferencesModel
import dev.sqrn.android.engine.AppInfoCache
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

object DonutBitmapRenderer {

    private const val MAX_REMOTE_VIEWS_PIXELS = 210_000
    private const val DEFAULT_ACCENT_HEX = "#7C6CF6"

    fun clampForRemoteViews(
        widthPx: Int,
        heightPx: Int,
        maxPixels: Int = MAX_REMOTE_VIEWS_PIXELS,
    ): Pair<Int, Int> {
        val safeW = widthPx.coerceIn(140, 1400)
        val safeH = heightPx.coerceIn(140, 1400)
        val total = safeW.toLong() * safeH.toLong()
        if (total <= maxPixels) return safeW to safeH
        val ratio = sqrt(maxPixels.toDouble() / total.toDouble())
        val scaledW = (safeW * ratio).roundToInt().coerceAtLeast(140)
        val scaledH = (safeH * ratio).roundToInt().coerceAtLeast(140)
        return scaledW to scaledH
    }

    fun renderTop3WidgetBitmap(
        context: Context,
        widthPx: Int,
        heightPx: Int,
        dayStats: DayStats,
        prefs: UiPreferencesModel,
        widgetStyle: Top3WidgetStyle,
        appInfoCache: AppInfoCache?,
    ): Bitmap {
        val (w, h) = clampForRemoteViews(widthPx, heightPx)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val baseDensity = context.resources.displayMetrics.density.coerceAtLeast(1f)
        val widthScale = if (widthPx > 0) w.toFloat() / widthPx.toFloat() else 1f
        val dp = (baseDensity * widthScale).coerceAtLeast(0.75f)
        val layoutScale = min(w / (164f * dp), h / (164f * dp)).coerceIn(0.74f, 1.38f)
        val s = dp * layoutScale

        val opacity = widgetStyle.opacity.coerceIn(0f, 1f)
        val baseBgColor = Top3WidgetPrefs.parseColorSafe(widgetStyle.bgColorHex)
        val bgLuminance = relativeLuminance(baseBgColor)
        val isAppDark = isDarkTheme(context, prefs.theme)
        val isRu = prefs.language == Language.RU

        val useLightInk = if (widgetStyle.autoContrast) {
            opacity < 0.22f || bgLuminance <= 0.36
        } else {
            isAppDark
        }
        val addTextShadow = opacity < 0.25f

        val cardRect = RectF(1f, 1f, w - 1f, h - 1f)
        val cornerRadius = min(24f * s, min(w, h) * 0.22f)

        // Glass card background + subtle sheen + edge highlight
        if (opacity >= 0.03f) {
            val fillAlpha = (opacity * 255f).roundToInt().coerceIn(0, 255)
            val fillColor = withAlpha(baseBgColor, fillAlpha)
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = fillColor
            }
            canvas.drawRoundRect(cardRect, cornerRadius, cornerRadius, bgPaint)

            // Soft top-left glass reflection
            val sheenAlpha = ((if (bgLuminance > 0.36) 24f else 18f) * opacity).roundToInt().coerceIn(0, 32)
            if (sheenAlpha > 0) {
                val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    shader = LinearGradient(
                        0f,
                        0f,
                        w.toFloat(),
                        h * 0.7f,
                        Color.argb(sheenAlpha, 255, 255, 255),
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRoundRect(cardRect, cornerRadius, cornerRadius, sheenPaint)
            }

            // Crisp hairline glass border
            val borderBase = if (bgLuminance > 0.36) Color.BLACK else Color.WHITE
            val borderAlpha = ((if (bgLuminance > 0.36) 28f else 38f) * max(0.3f, opacity))
                .roundToInt()
                .coerceIn(0, 64)
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = max(1f, 1f * dp)
                color = withAlpha(borderBase, borderAlpha)
            }
            val inset = borderPaint.strokeWidth / 2f
            canvas.drawRoundRect(
                RectF(inset, inset, w - inset, h - inset),
                cornerRadius,
                cornerRadius,
                borderPaint,
            )
        }

        val primaryInk = if (useLightInk) Color.parseColor("#F5F7FC") else Color.parseColor("#11131A")
        val secondaryInk = if (useLightInk) Color.parseColor("#A1AAC0") else Color.parseColor("#545C6E")
        val dividerInk = if (useLightInk) Color.argb(30, 255, 255, 255) else Color.argb(26, 17, 19, 26)
        val shadowColor = if (useLightInk) Color.argb(145, 0, 0, 0) else Color.argb(90, 255, 255, 255)

        val padX = 14f * s
        val padTop = 12f * s
        val padBottom = 11f * s
        val contentWidth = (w - padX * 2f).coerceAtLeast(40f)

        val captionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = secondaryInk
            textSize = 10.5f * s
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.03f
            if (addTextShadow) setShadowLayer(3f * s, 0f, 1f * s, shadowColor)
        }

        val totalPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryInk
            textSize = 22f * s
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            fontFeatureSettings = "tnum"
            if (addTextShadow) setShadowLayer(4f * s, 0f, 1.5f * s, shadowColor)
        }

        // Row 0: Caption ("Today" / "Сегодня") + subtle accent indicator
        val todayLabel = if (isRu) "Сегодня" else "Today"
        val captionFm = captionPaint.fontMetrics
        val captionBaseline = padTop - captionFm.ascent
        val accentDotRadius = 3.2f * s
        val accentHex = dayStats.donutSlices.firstOrNull()?.let {
            if (useLightInk) it.colorDark else it.colorLight
        } ?: DEFAULT_ACCENT_HEX
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Top3WidgetPrefs.parseColorSafe(accentHex, Color.parseColor(DEFAULT_ACCENT_HEX))
        }
        val dotCenterY = captionBaseline + (captionFm.ascent + captionFm.descent) * 0.5f
        canvas.drawCircle(padX + accentDotRadius, dotCenterY, accentDotRadius, dotPaint)
        canvas.drawText(todayLabel, padX + accentDotRadius * 2f + 5f * s, captionBaseline, captionPaint)

        // Subtle SQRN micro-tag top right
        val brandPaint = TextPaint(captionPaint).apply {
            textSize = 9f * s
            color = withAlpha(secondaryInk, 170)
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText("SQRN", w - padX, captionBaseline, brandPaint)

        // Row 1: Bold Total Time
        val totalText = formatDuration(dayStats.uniqueActiveMs, prefs.language)
        fitTextSize(totalPaint, totalText, contentWidth, minSizePx = 14f * s)
        val totalFm = totalPaint.fontMetrics
        val totalBaseline = captionBaseline + captionFm.descent + 2f * s - totalFm.ascent
        canvas.drawText(totalText, padX, totalBaseline, totalPaint)

        // Hairline divider
        val dividerY = totalBaseline + totalFm.descent + 6f * s
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = dividerInk
            strokeWidth = max(1f, 0.8f * dp)
        }
        canvas.drawLine(padX, dividerY, w - padX, dividerY, dividerPaint)

        // Top 3 Apps list
        val topApps = dayStats.apps
            .filter { it.durationMs > 0L }
            .sortedByDescending { it.durationMs }
            .take(3)

        val listTop = dividerY + 6f * s
        val listHeight = (h - padBottom - listTop).coerceAtLeast(24f)

        if (topApps.isEmpty()) {
            val emptyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = secondaryInk
                textSize = 11.5f * s
                textAlign = Paint.Align.CENTER
                if (addTextShadow) setShadowLayer(3f * s, 0f, 1f * s, shadowColor)
            }
            val emptyText = if (isRu) "Пока нет данных" else "No activity yet"
            val fm = emptyPaint.fontMetrics
            val centerY = listTop + listHeight * 0.5f - (fm.ascent + fm.descent) * 0.5f
            canvas.drawText(emptyText, w * 0.5f, centerY, emptyPaint)
            return bitmap
        }

        val slotCount = 3
        val rowHeight = listHeight / slotCount.toFloat()
        val iconSize = min(19.5f * s, rowHeight * 0.78f).coerceAtLeast(14f)
        val iconCorner = iconSize * 0.26f

        val namePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryInk
            textSize = min(11.8f * s, rowHeight * 0.48f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            if (addTextShadow) setShadowLayer(3f * s, 0f, 1f * s, shadowColor)
        }
        val durationPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = secondaryInk
            textSize = min(11.2f * s, rowHeight * 0.45f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            fontFeatureSettings = "tnum"
            textAlign = Paint.Align.RIGHT
            if (addTextShadow) setShadowLayer(3f * s, 0f, 1f * s, shadowColor)
        }

        topApps.forEachIndexed { index, row ->
            val rowCenterY = listTop + rowHeight * (index + 0.5f)
            val iconLeft = padX
            val iconTop = rowCenterY - iconSize * 0.5f
            val iconRect = RectF(iconLeft, iconTop, iconLeft + iconSize, iconTop + iconSize)

            val resolvedLabel = appInfoCache?.getAppLabel(row.packageName, row.appName) ?: row.appName
            val iconBitmap = appInfoCache?.getAppIconBitmap(
                row.packageName,
                row.appId,
                iconSize.roundToInt().coerceAtLeast(24),
            )

            if (iconBitmap != null) {
                drawRoundedBitmap(canvas, iconBitmap, iconRect, iconCorner)
            } else {
                val fallbackColorHex = row.customColor ?: if (useLightInk) row.colorDark else row.colorLight
                drawFallbackAppBadge(
                    canvas = canvas,
                    rect = iconRect,
                    cornerRadius = iconCorner,
                    tintColor = Top3WidgetPrefs.parseColorSafe(fallbackColorHex, Color.parseColor(DEFAULT_ACCENT_HEX)),
                    initial = resolvedLabel.firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                )
            }

            val durText = formatDuration(row.durationMs, prefs.language)
            val durWidth = durationPaint.measureText(durText)
            val textStartX = iconRect.right + 7f * s
            val maxNameWidth = (w - padX - durWidth - 6f * s - textStartX).coerceAtLeast(16f)
            val ellipsizedName = TextUtils.ellipsize(
                resolvedLabel,
                namePaint,
                maxNameWidth,
                TextUtils.TruncateAt.END,
            ).toString()

            val nameFm = namePaint.fontMetrics
            val nameBaseline = rowCenterY - (nameFm.ascent + nameFm.descent) * 0.5f
            canvas.drawText(ellipsizedName, textStartX, nameBaseline, namePaint)

            val durFm = durationPaint.fontMetrics
            val durBaseline = rowCenterY - (durFm.ascent + durFm.descent) * 0.5f
            canvas.drawText(durText, w - padX, durBaseline, durationPaint)
        }

        return bitmap
    }

    fun renderDonutWidgetBitmap(
        context: Context,
        widthPx: Int,
        heightPx: Int,
        dayStats: DayStats,
        prefs: UiPreferencesModel,
        widgetStyle: DonutWidgetStyle = DonutWidgetStyle(),
    ): Bitmap {
        val (w, h) = clampForRemoteViews(widthPx, heightPx)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val baseDensity = context.resources.displayMetrics.density.coerceAtLeast(1f)
        val widthScale = if (widthPx > 0) w.toFloat() / widthPx.toFloat() else 1f
        val dp = (baseDensity * widthScale).coerceAtLeast(0.75f)
        val minDim = min(w, h).toFloat()
        val s = (minDim / 164f).coerceIn(0.65f * dp, 1.55f * dp)

        val opacity = widgetStyle.opacity.coerceIn(0f, 1f)
        val baseBgColor = Top3WidgetPrefs.parseColorSafe(widgetStyle.bgColorHex)
        val bgLuminance = relativeLuminance(baseBgColor)
        val isAppDark = isDarkTheme(context, prefs.theme)
        val isRu = prefs.language == Language.RU
        val aspect = w.toFloat() / h.toFloat()
        val isWide = aspect >= 1.35f

        val useLightInk = if (widgetStyle.autoContrast) {
            opacity < 0.22f || bgLuminance <= 0.36
        } else {
            isAppDark
        }
        val addTextShadow = opacity < 0.25f

        val primaryInk = if (useLightInk) Color.parseColor("#F5F7FC") else Color.parseColor("#11131A")
        val secondaryInk = if (useLightInk) Color.parseColor("#A1AAC0") else Color.parseColor("#545C6E")
        val trackColor = if (useLightInk) {
            withAlpha(Color.parseColor("#2A3042"), if (opacity < 0.25f) 140 else 255)
        } else {
            withAlpha(Color.parseColor("#DCE2EE"), if (opacity < 0.25f) 160 else 255)
        }
        val innerRimColor = if (useLightInk) Color.argb(28, 255, 255, 255) else Color.argb(24, 17, 19, 26)
        val pillBg = if (useLightInk) {
            Color.argb(if (opacity < 0.25f) 90 else 44, 255, 255, 255)
        } else {
            Color.argb(if (opacity < 0.25f) 90 else 26, 17, 19, 26)
        }
        val shadowColor = if (useLightInk) Color.argb(150, 0, 0, 0) else Color.argb(95, 255, 255, 255)

        val cardRect = RectF(1f, 1f, w - 1f, h - 1f)
        val cornerRadius = min(24f * dp, minDim * 0.22f)

        // Glass card background + subtle ambient glow + glass sheen + hairline border
        if (opacity >= 0.03f) {
            val fillAlpha = (opacity * 255f).roundToInt().coerceIn(0, 255)
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = withAlpha(baseBgColor, fillAlpha)
            }
            canvas.drawRoundRect(cardRect, cornerRadius, cornerRadius, bgPaint)

            val clipPath = Path().apply {
                addRoundRect(cardRect, cornerRadius, cornerRadius, Path.Direction.CW)
            }

            if (bgLuminance <= 0.36 && opacity >= 0.12f) {
                val glowAlpha = (36f * opacity).roundToInt().coerceIn(0, 42)
                val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    shader = RadialGradient(
                        if (isWide) w * 0.26f else w * 0.5f,
                        h * 0.54f,
                        minDim * 0.72f,
                        Color.argb(glowAlpha, 124, 108, 246),
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.save()
                canvas.clipPath(clipPath)
                canvas.drawRect(cardRect, glowPaint)
                canvas.restore()
            }

            val sheenAlpha = ((if (bgLuminance > 0.36) 24f else 18f) * opacity).roundToInt().coerceIn(0, 32)
            if (sheenAlpha > 0) {
                val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    shader = LinearGradient(
                        0f,
                        0f,
                        w.toFloat(),
                        h * 0.7f,
                        Color.argb(sheenAlpha, 255, 255, 255),
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRoundRect(cardRect, cornerRadius, cornerRadius, sheenPaint)
            }

            val borderBase = if (bgLuminance > 0.36) Color.BLACK else Color.WHITE
            val borderAlpha = ((if (bgLuminance > 0.36) 28f else 38f) * max(0.3f, opacity))
                .roundToInt()
                .coerceIn(0, 64)
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = max(1f, 1f * dp)
                color = withAlpha(borderBase, borderAlpha)
            }
            val bInset = borderPaint.strokeWidth / 2f
            canvas.drawRoundRect(
                RectF(bInset, bInset, w - bInset, h - bInset),
                cornerRadius,
                cornerRadius,
                borderPaint,
            )
        }

        val effectiveGroupBy = widgetStyle.groupBy
        val slices = resolveSlicesForGroupBy(dayStats, effectiveGroupBy)
        val tagText = when (effectiveGroupBy) {
            GroupBy.CATEGORY -> if (isRu) "Категории" else "Categories"
            GroupBy.APP -> if (isRu) "Приложения" else "Apps"
        }
        val todayText = if (isRu) "Сегодня" else "Today"
        val totalText = formatDuration(dayStats.uniqueActiveMs, prefs.language)

        val padX = 14f * s
        val padY = 12f * s

        if (!isWide) {
            // Compact layout: Top tag + centered Smoked Obsidian Jewel Donut
            val tagPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = secondaryInk
                textSize = 10f * s
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                if (addTextShadow) setShadowLayer(3f * s, 0f, 1f * s, shadowColor)
            }
            val tagWidth = tagPaint.measureText(tagText)
            val tagPadH = 7f * s
            val tagPadV = 3.5f * s
            val tagFm = tagPaint.fontMetrics
            val tagHeight = (tagFm.descent - tagFm.ascent) + tagPadV * 2f
            val tagRect = RectF(padX, padY, padX + tagWidth + tagPadH * 2f, padY + tagHeight)

            val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = pillBg
            }
            canvas.drawRoundRect(tagRect, tagHeight * 0.5f, tagHeight * 0.5f, pillPaint)
            val tagBaseline = tagRect.centerY() - (tagFm.ascent + tagFm.descent) * 0.5f
            canvas.drawText(tagText, tagRect.left + tagPadH, tagBaseline, tagPaint)

            val brandPaint = TextPaint(tagPaint).apply {
                textSize = 9f * s
                color = withAlpha(secondaryInk, 165)
                textAlign = Paint.Align.RIGHT
            }
            canvas.drawText("SQRN", w - padX, tagBaseline, brandPaint)

            val donutAreaTop = tagRect.bottom + 6f * s
            val donutAreaBottom = h - padY
            val availW = (w - padX * 2f).coerceAtLeast(48f)
            val availH = (donutAreaBottom - donutAreaTop).coerceAtLeast(48f)
            val outerDiameter = min(availW, availH) * 0.94f
            val cx = w * 0.5f
            val cy = donutAreaTop + availH * 0.5f

            drawJewelDonut(
                canvas = canvas,
                cx = cx,
                cy = cy,
                outerDiameter = outerDiameter,
                slices = slices,
                isDark = useLightInk,
                trackColor = trackColor,
                innerRimColor = innerRimColor,
                primaryInk = primaryInk,
                secondaryInk = secondaryInk,
                totalText = totalText,
                captionText = todayText,
                scale = s,
                addTextShadow = addTextShadow,
                shadowColor = shadowColor,
            )
        } else {
            // Wide layout: Left Donut + Right Legend (4-6 slices)
            val innerH = (h - padY * 2f).coerceAtLeast(48f)
            val donutRegionSize = min(innerH, (w - padX * 2f) * 0.44f)
            val cx = padX + donutRegionSize * 0.5f
            val cy = h * 0.5f

            drawJewelDonut(
                canvas = canvas,
                cx = cx,
                cy = cy,
                outerDiameter = donutRegionSize * 0.94f,
                slices = slices,
                isDark = useLightInk,
                trackColor = trackColor,
                innerRimColor = innerRimColor,
                primaryInk = primaryInk,
                secondaryInk = secondaryInk,
                totalText = totalText,
                captionText = todayText,
                scale = s,
                addTextShadow = addTextShadow,
                shadowColor = shadowColor,
            )

            // Right legend column
            val legendLeft = padX + donutRegionSize + 14f * s
            val legendRight = w - padX
            val legendWidth = (legendRight - legendLeft).coerceAtLeast(48f)

            val headerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = secondaryInk
                textSize = 10.5f * s
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                if (addTextShadow) setShadowLayer(3f * s, 0f, 1f * s, shadowColor)
            }
            val headerFm = headerPaint.fontMetrics
            val headerBaseline = padY - headerFm.ascent
            canvas.drawText(tagText, legendLeft, headerBaseline, headerPaint)

            val brandPaint = TextPaint(headerPaint).apply {
                textSize = 9f * s
                color = withAlpha(secondaryInk, 160)
                textAlign = Paint.Align.RIGHT
            }
            canvas.drawText("SQRN", legendRight, headerBaseline, brandPaint)

            val dividerY = headerBaseline + headerFm.descent + 5f * s
            val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (useLightInk) Color.argb(30, 255, 255, 255) else Color.argb(26, 17, 19, 26)
                strokeWidth = max(1f, 0.8f * dp)
            }
            canvas.drawLine(legendLeft, dividerY, legendRight, dividerY, dividerPaint)

            val rowsTop = dividerY + 6f * s
            val rowsHeight = (h - padY - rowsTop).coerceAtLeast(24f)

            if (slices.isEmpty()) {
                val emptyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = secondaryInk
                    textSize = 11.5f * s
                    if (addTextShadow) setShadowLayer(3f * s, 0f, 1f * s, shadowColor)
                }
                val emptyText = if (isRu) "Пока нет данных" else "No activity yet"
                val fm = emptyPaint.fontMetrics
                val cyEmpty = rowsTop + rowsHeight * 0.5f - (fm.ascent + fm.descent) * 0.5f
                canvas.drawText(emptyText, legendLeft, cyEmpty, emptyPaint)
            } else {
                val maxLegendRows = (rowsHeight / (19f * s)).toInt().coerceIn(4, 6)
                val visibleSlices = slices.take(maxLegendRows)
                val rowHeight = rowsHeight / visibleSlices.size.coerceAtLeast(4).toFloat()

                val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = primaryInk
                    textSize = min(11.2f * s, rowHeight * 0.52f)
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
                    if (addTextShadow) setShadowLayer(3f * s, 0f, 1f * s, shadowColor)
                }
                val metricPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = secondaryInk
                    textSize = min(10.6f * s, rowHeight * 0.48f)
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    fontFeatureSettings = "tnum"
                    textAlign = Paint.Align.RIGHT
                    if (addTextShadow) setShadowLayer(3f * s, 0f, 1f * s, shadowColor)
                }
                val dotRadius = min(4f * s, rowHeight * 0.24f)
                val showPctAndDuration = legendWidth >= 145f * s

                visibleSlices.forEachIndexed { idx, slice ->
                    val rowCy = rowsTop + rowHeight * (idx + 0.5f)
                    val dotColor = Top3WidgetPrefs.parseColorSafe(
                        if (useLightInk) slice.colorDark else slice.colorLight,
                        Color.parseColor(DEFAULT_ACCENT_HEX),
                    )
                    val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.FILL
                        color = dotColor
                    }
                    canvas.drawCircle(legendLeft + dotRadius, rowCy, dotRadius, dotPaint)

                    val pct = (slice.share * 100f).roundToInt().coerceIn(0, 100)
                    val dur = formatDuration(slice.durationMs, prefs.language)
                    val metricText = if (showPctAndDuration) "$dur · $pct%" else "$dur"
                    val metricWidth = metricPaint.measureText(metricText)

                    val labelStartX = legendLeft + dotRadius * 2f + 7f * s
                    val availLabelW = (legendRight - metricWidth - 8f * s - labelStartX).coerceAtLeast(16f)
                    val labelText = TextUtils.ellipsize(
                        slice.label,
                        labelPaint,
                        availLabelW,
                        TextUtils.TruncateAt.END,
                    ).toString()

                    val lFm = labelPaint.fontMetrics
                    canvas.drawText(
                        labelText,
                        labelStartX,
                        rowCy - (lFm.ascent + lFm.descent) * 0.5f,
                        labelPaint,
                    )

                    val mFm = metricPaint.fontMetrics
                    canvas.drawText(
                        metricText,
                        legendRight,
                        rowCy - (mFm.ascent + mFm.descent) * 0.5f,
                        metricPaint,
                    )
                }
            }
        }

        return bitmap
    }

    private fun drawJewelDonut(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        outerDiameter: Float,
        slices: List<DonutSlice>,
        isDark: Boolean,
        trackColor: Int,
        innerRimColor: Int,
        primaryInk: Int,
        secondaryInk: Int,
        totalText: String,
        captionText: String,
        scale: Float,
        addTextShadow: Boolean = false,
        shadowColor: Int = Color.TRANSPARENT,
    ) {
        val strokeWidth = (outerDiameter * 0.155f).coerceAtLeast(8f)
        val radius = (outerDiameter - strokeWidth) * 0.5f
        val oval = RectF(cx - radius, cy - radius, cx + radius, cy + radius)

        // Base track ring
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            this.strokeWidth = strokeWidth
            color = trackColor
            strokeCap = Paint.Cap.BUTT
        }
        canvas.drawOval(oval, trackPaint)

        // Slices with crisp 2.5° gaps
        val activeSlices = slices.filter { it.durationMs > 0L }
        val totalSliceMs = activeSlices.sumOf { it.durationMs }.coerceAtLeast(1L)

        if (activeSlices.size == 1) {
            val only = activeSlices.first()
            val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                this.strokeWidth = strokeWidth
                strokeCap = Paint.Cap.BUTT
                color = Top3WidgetPrefs.parseColorSafe(
                    if (isDark) only.colorDark else only.colorLight,
                    Color.parseColor(DEFAULT_ACCENT_HEX),
                )
            }
            canvas.drawArc(oval, -90f, 360f, false, arcPaint)
        } else if (activeSlices.size > 1) {
            val gapDeg = 2.5f
            var currentAngle = -90f
            val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                this.strokeWidth = strokeWidth
                strokeCap = Paint.Cap.BUTT
            }

            activeSlices.forEach { slice ->
                val rawSweep = (slice.durationMs.toFloat() / totalSliceMs.toFloat()) * 360f
                val effectiveGap = min(gapDeg, rawSweep * 0.42f)
                val drawSweep = (rawSweep - effectiveGap).coerceAtLeast(0.8f)
                arcPaint.color = Top3WidgetPrefs.parseColorSafe(
                    if (isDark) slice.colorDark else slice.colorLight,
                    Color.parseColor(DEFAULT_ACCENT_HEX),
                )
                canvas.drawArc(oval, currentAngle + effectiveGap * 0.5f, drawSweep, false, arcPaint)
                currentAngle += rawSweep
            }
        }

        // Subtle inner rim for Smoked Obsidian Jewel depth
        val innerHoleRadius = (radius - strokeWidth * 0.5f).coerceAtLeast(10f)
        val innerRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            this.strokeWidth = max(1f, 0.8f * scale)
            color = innerRimColor
        }
        canvas.drawCircle(cx, cy, innerHoleRadius - innerRimPaint.strokeWidth, innerRimPaint)

        // Inner total + caption readout
        val maxInnerWidth = innerHoleRadius * 1.62f
        val totalPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryInk
            textSize = min(19f * scale, innerHoleRadius * 0.54f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            fontFeatureSettings = "tnum"
            textAlign = Paint.Align.CENTER
            if (addTextShadow) setShadowLayer(4f * scale, 0f, 1.5f * scale, shadowColor)
        }
        fitTextSize(totalPaint, totalText, maxInnerWidth, minSizePx = 10f * scale)

        val captionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = secondaryInk
            textSize = min(10f * scale, innerHoleRadius * 0.28f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
            if (addTextShadow) setShadowLayer(3f * scale, 0f, 1f * scale, shadowColor)
        }
        fitTextSize(captionPaint, captionText, maxInnerWidth, minSizePx = 8f * scale)

        val tFm = totalPaint.fontMetrics
        val cFm = captionPaint.fontMetrics
        val tHeight = tFm.descent - tFm.ascent
        val cHeight = cFm.descent - cFm.ascent
        val gapY = 2f * scale
        val blockTop = cy - (tHeight + gapY + cHeight) * 0.5f

        val totalBaseline = blockTop - tFm.ascent
        val captionBaseline = totalBaseline + tFm.descent + gapY - cFm.ascent

        canvas.drawText(totalText, cx, totalBaseline, totalPaint)
        canvas.drawText(captionText, cx, captionBaseline, captionPaint)
    }

    private fun resolveSlicesForGroupBy(dayStats: DayStats, groupBy: GroupBy): List<DonutSlice> {
        if (dayStats.groupBy == groupBy && dayStats.donutSlices.isNotEmpty()) {
            return dayStats.donutSlices.filter { it.durationMs > 0L }.sortedByDescending { it.durationMs }
        }
        if (dayStats.apps.isEmpty()) {
            return dayStats.donutSlices.filter { it.durationMs > 0L }.sortedByDescending { it.durationMs }
        }
        val activeApps = dayStats.apps.filter { it.durationMs > 0L }
        val totalMs = activeApps.sumOf { it.durationMs }.coerceAtLeast(1L)

        return when (groupBy) {
            GroupBy.APP -> activeApps
                .sortedByDescending { it.durationMs }
                .map { app ->
                    DonutSlice(
                        id = app.appId,
                        label = app.appName,
                        colorDark = app.customColor ?: app.colorDark,
                        colorLight = app.customColor ?: app.colorLight,
                        iconKey = null,
                        durationMs = app.durationMs,
                        share = app.durationMs.toFloat() / totalMs.toFloat(),
                    )
                }

            GroupBy.CATEGORY -> activeApps
                .groupBy { it.categoryId }
                .map { (catId, rows) ->
                    val first = rows.first()
                    val sum = rows.sumOf { it.durationMs }
                    DonutSlice(
                        id = catId,
                        label = first.categoryName,
                        colorDark = first.colorDark,
                        colorLight = first.colorLight,
                        iconKey = null,
                        durationMs = sum,
                        share = sum.toFloat() / totalMs.toFloat(),
                    )
                }
                .sortedByDescending { it.durationMs }
        }
    }

    private fun drawRoundedBitmap(canvas: Canvas, bitmap: Bitmap, dest: RectF, radius: Float) {
        canvas.save()
        val clip = Path().apply { addRoundRect(dest, radius, radius, Path.Direction.CW) }
        canvas.clipPath(clip)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(bitmap, null, dest, paint)
        canvas.restore()
    }

    private fun drawFallbackAppBadge(
        canvas: Canvas,
        rect: RectF,
        cornerRadius: Float,
        tintColor: Int,
        initial: String,
    ) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = withAlpha(tintColor, 220)
        }
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, bgPaint)

        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (relativeLuminance(tintColor) > 0.45) Color.parseColor("#11131A") else Color.WHITE
            textSize = rect.height() * 0.54f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val fm = textPaint.fontMetrics
        canvas.drawText(initial, rect.centerX(), rect.centerY() - (fm.ascent + fm.descent) * 0.5f, textPaint)
    }

    private fun fitTextSize(paint: TextPaint, text: String, maxWidth: Float, minSizePx: Float) {
        var size = paint.textSize
        while (size > minSizePx && paint.measureText(text) > maxWidth) {
            size *= 0.92f
            paint.textSize = size.coerceAtLeast(minSizePx)
        }
    }

    fun formatDuration(durationMs: Long, language: Language): String {
        if (durationMs <= 0L) {
            return if (language == Language.RU) "0м" else "0m"
        }
        if (durationMs < 60_000L) {
            return if (language == Language.RU) "<1м" else "<1m"
        }
        val totalMin = (durationMs / 60_000L).toInt()
        val hours = totalMin / 60
        val mins = totalMin % 60
        return if (language == Language.RU) {
            when {
                hours > 0 && mins > 0 -> "${hours}ч ${mins}м"
                hours > 0 -> "${hours}ч"
                else -> "${mins}м"
            }
        } else {
            when {
                hours > 0 && mins > 0 -> "${hours}h ${mins}m"
                hours > 0 -> "${hours}h"
                else -> "${mins}m"
            }
        }
    }

    fun isDarkTheme(context: Context, theme: ThemePreference): Boolean {
        return when (theme) {
            ThemePreference.DARK -> true
            ThemePreference.LIGHT -> false
            ThemePreference.SYSTEM -> {
                val nightMask = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                nightMask == Configuration.UI_MODE_NIGHT_YES
            }
        }
    }

    fun relativeLuminance(color: Int): Double {
        fun linearize(channel: Int): Double {
            val s = channel / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * linearize(Color.red(color)) +
            0.7152 * linearize(Color.green(color)) +
            0.0722 * linearize(Color.blue(color))
    }

    private fun withAlpha(color: Int, alpha: Int): Int {
        return Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
    }
}

fun renderTop3WidgetBitmap(
    context: Context,
    widthPx: Int,
    heightPx: Int,
    dayStats: DayStats,
    prefs: UiPreferencesModel,
    widgetStyle: Top3WidgetStyle,
    appInfoCache: AppInfoCache?,
): Bitmap = DonutBitmapRenderer.renderTop3WidgetBitmap(
    context = context,
    widthPx = widthPx,
    heightPx = heightPx,
    dayStats = dayStats,
    prefs = prefs,
    widgetStyle = widgetStyle,
    appInfoCache = appInfoCache,
)

fun renderDonutWidgetBitmap(
    context: Context,
    widthPx: Int,
    heightPx: Int,
    dayStats: DayStats,
    prefs: UiPreferencesModel,
    widgetStyle: DonutWidgetStyle = DonutWidgetStyle(),
): Bitmap = DonutBitmapRenderer.renderDonutWidgetBitmap(
    context = context,
    widthPx = widthPx,
    heightPx = heightPx,
    dayStats = dayStats,
    prefs = prefs,
    widgetStyle = widgetStyle,
)
