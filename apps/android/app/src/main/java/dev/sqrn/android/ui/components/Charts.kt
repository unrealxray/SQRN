package dev.sqrn.android.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sqrn.android.data.model.DayBarBucket
import dev.sqrn.android.data.model.DonutSlice
import dev.sqrn.android.data.model.Language
import dev.sqrn.android.data.model.MonthDayCell
import dev.sqrn.android.data.model.WeekBarMode
import dev.sqrn.android.data.model.YearGridDay
import dev.sqrn.android.data.model.YearMonthBar
import dev.sqrn.android.data.model.YearStats
import dev.sqrn.android.ui.i18n.fmtDuration
import dev.sqrn.android.ui.i18n.fmtDurationCompact
import dev.sqrn.android.ui.i18n.sqrnStrings
import dev.sqrn.android.ui.theme.LocalSqrnColors
import dev.sqrn.android.ui.theme.resolveColor
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

private data class DonutArcSpec(
    val slice: DonutSlice,
    val startAngle: Float,
    val sweepAngle: Float,
    val color: Color,
)

/**
 * Smoked Obsidian Jewel Donut chart with 2.5° sweep gaps, tap-to-select slice highlighting,
 * and interactive legend rows.
 */
@Composable
fun DonutChartCanvas(
    slices: List<DonutSlice>,
    totalMs: Long,
    lang: Language,
    isDark: Boolean,
    showLegend: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val palette = LocalSqrnColors.current
    val s = remember(lang) { sqrnStrings(lang) }
    val validSlices = remember(slices) { slices.filter { it.durationMs > 0L } }

    var selectedId by remember(validSlices) { mutableStateOf<String?>(null) }
    val selectedSlice = remember(validSlices, selectedId) {
        validSlices.firstOrNull { it.id == selectedId }
    }

    val arcs = remember(validSlices, isDark) {
        buildDonutArcs(validSlices, isDark)
    }

    val ringSize = 212.dp
    val baseStroke = 22.dp
    val selectedExtraStroke = 5.dp

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            modifier = Modifier.size(ringSize),
            contentAlignment = Alignment.Center,
        ) {
            val density = LocalDensity.current
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(arcs) {
                        detectTapGestures { offset ->
                            if (arcs.isEmpty()) return@detectTapGestures
                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            val dx = offset.x - cx
                            val dy = offset.y - cy
                            val dist = hypot(dx, dy)
                            val strokePx = with(density) { baseStroke.toPx() }
                            val padPx = with(density) { 18.dp.toPx() }
                            val outerR = minOf(cx, cy) - with(density) { 6.dp.toPx() }
                            val innerR = outerR - strokePx

                            if (dist < innerR - padPx * 0.6f) {
                                selectedId = null
                                return@detectTapGestures
                            }
                            if (dist <= outerR + padPx) {
                                var deg = (atan2(dy, dx) * 180.0 / PI).toFloat() + 90f
                                if (deg < 0f) deg += 360f
                                val hit = arcs.firstOrNull { arc ->
                                    val startNorm = ((arc.startAngle + 90f) % 360f + 360f) % 360f
                                    val endNorm = startNorm + arc.sweepAngle
                                    deg in startNorm..endNorm
                                }
                                selectedId = if (hit != null && hit.slice.id == selectedId) {
                                    null
                                } else {
                                    hit?.slice?.id
                                }
                            }
                        }
                    },
            ) {
                val baseStrokePx = baseStroke.toPx()
                val extraPx = selectedExtraStroke.toPx()
                val inset = baseStrokePx / 2f + extraPx + 4.dp.toPx()
                val diameter = minOf(size.width, size.height) - inset * 2f
                if (diameter <= 0f) return@Canvas

                val topLeft = Offset(
                    x = (size.width - diameter) / 2f,
                    y = (size.height - diameter) / 2f,
                )
                val arcSize = Size(diameter, diameter)

                // Subtle obsidian base track
                drawArc(
                    color = if (isDark) palette.surface3 else palette.surface3.copy(alpha = 0.85f),
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = baseStrokePx, cap = StrokeCap.Butt),
                )

                // Subtle inner jewel bezel hairline
                val innerBezelRadius = diameter / 2f - baseStrokePx / 2f - 4.dp.toPx()
                if (innerBezelRadius > 0f) {
                    drawCircle(
                        color = palette.line,
                        radius = innerBezelRadius,
                        center = Offset(size.width / 2f, size.height / 2f),
                        style = Stroke(width = 1.dp.toPx()),
                    )
                }

                for (arc in arcs) {
                    val isSelected = selectedId != null && arc.slice.id == selectedId
                    val isDimmed = selectedId != null && !isSelected
                    val strokeW = if (isSelected) baseStrokePx + extraPx else baseStrokePx
                    val arcColor = when {
                        isDimmed -> arc.color.copy(alpha = 0.26f)
                        else -> arc.color
                    }

                    // Soft luminous halo behind active/selected jewel slice
                    if (isSelected) {
                        drawArc(
                            color = arc.color.copy(alpha = if (isDark) 0.24f else 0.16f),
                            startAngle = arc.startAngle,
                            sweepAngle = arc.sweepAngle,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokeW + 8.dp.toPx(), cap = StrokeCap.Butt),
                        )
                    }

                    drawArc(
                        color = arcColor,
                        startAngle = arc.startAngle,
                        sweepAngle = arc.sweepAngle,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokeW, cap = StrokeCap.Butt),
                    )
                }
            }

            // Center metric readout
            Column(
                modifier = Modifier.padding(horizontal = 36.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (selectedSlice != null) {
                    val sliceColor = selectedSlice.resolveColor(isDark)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(sliceColor),
                        )
                        Text(
                            text = selectedSlice.label,
                            color = palette.ink2,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = fmtDuration(selectedSlice.durationMs, lang),
                        color = palette.ink,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                    )
                    Text(
                        text = "${(selectedSlice.share * 100f).roundToInt()}%",
                        color = sliceColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                } else {
                    Text(
                        text = fmtDuration(totalMs, lang),
                        color = palette.ink,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                    )
                    Text(
                        text = if (totalMs > 0L) s.screenTime else s.noData,
                        color = palette.ink2,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Optional interactive legend rows (hidden on Day screen where unified list sits directly below)
        if (showLegend && validSlices.isNotEmpty()) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                validSlices.forEach { slice ->
                    val isSelected = slice.id == selectedId
                    val isDimmed = selectedId != null && !isSelected
                    val sliceColor = slice.resolveColor(isDark)
                    val rowBg = if (isSelected) {
                        sliceColor.copy(alpha = if (isDark) 0.14f else 0.10f)
                    } else {
                        Color.Transparent
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(rowBg)
                            .clickable(role = Role.Button) {
                                selectedId = if (isSelected) null else slice.id
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (!slice.iconKey.isNullOrBlank()) {
                            CategoryBadge(
                                iconKey = slice.iconKey,
                                color = if (isDimmed) sliceColor.copy(alpha = 0.45f) else sliceColor,
                                size = 30.dp,
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(if (isDimmed) sliceColor.copy(alpha = 0.45f) else sliceColor),
                            )
                        }

                        Text(
                            text = slice.label,
                            color = if (isDimmed) palette.ink3 else palette.ink,
                            fontSize = 14.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )

                        Text(
                            text = fmtDuration(slice.durationMs, lang),
                            color = if (isDimmed) palette.ink3 else palette.ink,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                        )

                        Text(
                            text = "${(slice.share * 100f).roundToInt()}%",
                            color = if (isSelected) sliceColor else palette.ink3,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            textAlign = TextAlign.End,
                            modifier = Modifier.width(38.dp),
                            style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                        )
                    }
                }
            }
        }
    }
}

private fun buildDonutArcs(slices: List<DonutSlice>, isDark: Boolean): List<DonutArcSpec> {
    if (slices.isEmpty()) return emptyList()
    if (slices.size == 1) {
        val only = slices.first()
        return listOf(
            DonutArcSpec(
                slice = only,
                startAngle = -90f,
                sweepAngle = 360f,
                color = only.resolveColor(isDark),
            ),
        )
    }

    val gapDeg = 2.5f
    val totalGap = gapDeg * slices.size
    val availableSweep = (360f - totalGap).coerceAtLeast(60f)
    val totalMs = slices.sumOf { it.durationMs }.coerceAtLeast(1L)

    // Ensure tiny non-zero slices stay visible, then normalize cleanly to availableSweep
    val minSliceDeg = (availableSweep / slices.size).coerceAtMost(4f)
    val rawSweeps = slices.map { slice ->
        ((slice.durationMs.toDouble() / totalMs.toDouble()) * availableSweep).toFloat()
            .coerceAtLeast(minSliceDeg)
    }
    val rawSum = rawSweeps.sum().coerceAtLeast(1f)
    val scale = availableSweep / rawSum

    var cursor = -90f + gapDeg / 2f
    return slices.mapIndexed { idx, slice ->
        val sweep = rawSweeps[idx] * scale
        val spec = DonutArcSpec(
            slice = slice,
            startAngle = cursor,
            sweepAngle = sweep,
            color = slice.resolveColor(isDark),
        )
        cursor += sweep + gapDeg
        spec
    }
}

/**
 * 7-day stacked/total translucent capsule bar chart with a dashed daily-average line
 * anchored to a dedicated right gutter label (guaranteed zero overlap with Sunday).
 */
@Composable
fun WeekBarChartCanvas(
    days: List<DayBarBucket>,
    dailyAvgMs: Long,
    mode: WeekBarMode,
    lang: Language,
    isDark: Boolean,
    onSelectDate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalSqrnColors.current
    val s = remember(lang) { sqrnStrings(lang) }
    val normalizedDays = remember(days) { days.sortedBy { it.weekday } }

    var inspectedDateIso by remember(normalizedDays) {
        mutableStateOf(
            normalizedDays.maxByOrNull { it.uniqueActiveMs }
                ?.takeIf { it.uniqueActiveMs > 0L }
                ?.dateIso
                ?: normalizedDays.lastOrNull()?.dateIso,
        )
    }
    val inspectedDay = remember(normalizedDays, inspectedDateIso) {
        normalizedDays.firstOrNull { it.dateIso == inspectedDateIso }
    }

    val maxMs = remember(normalizedDays, dailyAvgMs) {
        val peak = maxOf(
            normalizedDays.maxOfOrNull { it.uniqueActiveMs } ?: 0L,
            dailyAvgMs,
            3_600_000L,
        )
        (peak * 1.15).toLong().coerceAtLeast(3_600_000L)
    }

    val barAreaHeight = 176.dp
    val rightGutterWidth = 58.dp
    val avgFraction = if (dailyAvgMs > 0L) (dailyAvgMs.toFloat() / maxMs.toFloat()).coerceIn(0f, 1f) else 0f
    val animatedAvgFraction by animateFloatAsState(
        targetValue = avgFraction,
        animationSpec = tween(durationMillis = 280),
        label = "weekAvgFraction",
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Bar canvas + dedicated right gutter for avg label
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(barAreaHeight),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val chartH = size.height
                    val chartW = size.width
                    val count = normalizedDays.size.coerceAtLeast(7)
                    val colW = chartW / count
                    val barW = (colW * 0.56f).coerceIn(14.dp.toPx(), 32.dp.toPx())
                    val cornerPx = (barW * 0.34f).coerceAtMost(10.dp.toPx())
                    val segGapPx = 2.dp.toPx()

                    // Horizontal subtle gridlines (0%, 50%, 100%)
                    for (step in 0..2) {
                        val y = chartH * (1f - step * 0.5f)
                        drawLine(
                            color = palette.line,
                            start = Offset(0f, y),
                            end = Offset(chartW, y),
                            strokeWidth = 1.dp.toPx(),
                        )
                    }

                    normalizedDays.forEachIndexed { idx, bucket ->
                        val left = idx * colW + (colW - barW) / 2f
                        val isInspected = bucket.dateIso == inspectedDateIso

                        // Column highlight behind inspected bar
                        if (isInspected) {
                            drawRoundRect(
                                color = palette.brand.copy(alpha = if (isDark) 0.10f else 0.08f),
                                topLeft = Offset(idx * colW + 2.dp.toPx(), 0f),
                                size = Size((colW - 4.dp.toPx()).coerceAtLeast(0f), chartH),
                                cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx()),
                            )
                        }

                        if (bucket.uniqueActiveMs <= 0L) {
                            // Empty day tiny pill stub
                            val stubH = 4.dp.toPx()
                            drawRoundRect(
                                color = palette.surface3,
                                topLeft = Offset(left, chartH - stubH),
                                size = Size(barW, stubH),
                                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                            )
                            return@forEachIndexed
                        }

                        val totalH = ((bucket.uniqueActiveMs.toFloat() / maxMs.toFloat()) * chartH)
                            .coerceIn(6.dp.toPx(), chartH)
                        val slices = bucket.categorySlices.filter { it.durationMs > 0L }

                        if (mode == WeekBarMode.TOTAL || slices.isEmpty()) {
                            val topY = chartH - totalH
                            val topColor = palette.brand.copy(alpha = if (isInspected) 0.96f else 0.80f)
                            val bottomColor = palette.brand.copy(alpha = if (isInspected) 0.68f else 0.48f)
                            drawRoundRect(
                                brush = Brush.verticalGradient(
                                    colors = listOf(topColor, bottomColor),
                                    startY = topY,
                                    endY = chartH,
                                ),
                                topLeft = Offset(left, topY),
                                size = Size(barW, totalH),
                                cornerRadius = CornerRadius(cornerPx, cornerPx),
                            )
                            // Luminous rim
                            drawRoundRect(
                                color = palette.brand.copy(alpha = if (isDark) 0.55f else 0.35f),
                                topLeft = Offset(left, topY),
                                size = Size(barW, totalH),
                                cornerRadius = CornerRadius(cornerPx, cornerPx),
                                style = Stroke(width = 1.dp.toPx()),
                            )
                        } else {
                            val sliceTotal = slices.sumOf { it.durationMs }.coerceAtLeast(1L)
                            val usableH = (totalH - segGapPx * (slices.size - 1)).coerceAtLeast(4.dp.toPx())
                            var bottomCursor = chartH
                            slices.forEachIndexed { sIdx, slice ->
                                val segH = ((slice.durationMs.toFloat() / sliceTotal.toFloat()) * usableH)
                                    .coerceAtLeast(3.dp.toPx())
                                val topY = (bottomCursor - segH).coerceAtLeast(0f)
                                val actualH = (bottomCursor - topY).coerceAtLeast(2.dp.toPx())
                                val baseColor = slice.resolveColor(isDark)
                                val fillAlpha = if (isInspected) 0.90f else 0.74f
                                val r = if (sIdx == 0 || sIdx == slices.lastIndex) cornerPx * 0.75f else 4.dp.toPx()

                                drawRoundRect(
                                    color = baseColor.copy(alpha = fillAlpha),
                                    topLeft = Offset(left, topY),
                                    size = Size(barW, actualH),
                                    cornerRadius = CornerRadius(r, r),
                                )
                                bottomCursor = topY - segGapPx
                            }
                        }
                    }

                    // Dashed daily-average line terminating cleanly at right edge of bar canvas
                    if (dailyAvgMs > 0L) {
                        val avgY = (chartH * (1f - animatedAvgFraction)).coerceIn(4.dp.toPx(), chartH - 4.dp.toPx())
                        drawLine(
                            color = palette.brand.copy(alpha = if (isDark) 0.85f else 0.75f),
                            start = Offset(0f, avgY),
                            end = Offset(chartW, avgY),
                            strokeWidth = 1.5.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(
                                intervals = floatArrayOf(7.dp.toPx(), 5.dp.toPx()),
                                phase = 0f,
                            ),
                        )
                    }
                }

                // Full-height tappable column targets
                Row(modifier = Modifier.fillMaxSize()) {
                    normalizedDays.forEach { bucket ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clickable(role = Role.Button) {
                                    if (inspectedDateIso == bucket.dateIso) {
                                        onSelectDate(bucket.dateIso)
                                    } else {
                                        inspectedDateIso = bucket.dateIso
                                    }
                                },
                        )
                    }
                }
            }

            // Dedicated right gutter for avg label (zero overlap with Sun)
            Box(
                modifier = Modifier
                    .width(rightGutterWidth)
                    .fillMaxHeight()
                    .padding(start = 6.dp),
            ) {
                if (dailyAvgMs > 0L) {
                    val badgeHeight = 36.dp
                    val rawOffsetY = (barAreaHeight * (1f - animatedAvgFraction)) - (badgeHeight / 2)
                    val clampedY by animateDpAsState(
                        targetValue = rawOffsetY.coerceIn(0.dp, barAreaHeight - badgeHeight),
                        animationSpec = tween(durationMillis = 280),
                        label = "avgGutterY",
                    )

                    Column(
                        modifier = Modifier
                            .offset(y = clampedY)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(palette.brand.copy(alpha = if (isDark) 0.16f else 0.12f))
                            .border(
                                width = 1.dp,
                                color = palette.brand.copy(alpha = 0.34f),
                                shape = RoundedCornerShape(8.dp),
                            )
                            .padding(horizontal = 4.dp, vertical = 3.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = s.avgShort,
                            color = palette.ink2,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                        )
                        Text(
                            text = fmtDurationCompact(dailyAvgMs, lang),
                            color = palette.brand,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                        )
                    }
                }
            }
        }

        // Weekday labels aligned 1:1 with columns (>=48dp touch height)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(modifier = Modifier.weight(1f)) {
                normalizedDays.forEach { bucket ->
                    val label = s.weekdaysShort.getOrElse((bucket.weekday - 1).coerceIn(0, 6)) { "" }
                    val isInspected = bucket.dateIso == inspectedDateIso
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (isInspected) palette.surface2 else Color.Transparent,
                            )
                            .clickable(role = Role.Button) {
                                if (isInspected) {
                                    onSelectDate(bucket.dateIso)
                                } else {
                                    inspectedDateIso = bucket.dateIso
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            color = if (isInspected) palette.ink else palette.ink3,
                            fontSize = 12.sp,
                            fontWeight = if (isInspected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.width(rightGutterWidth))
        }

        // Inspected day quick bar
        if (inspectedDay != null) {
            DayInspectStrip(
                dateIso = inspectedDay.dateIso,
                durationMs = inspectedDay.uniqueActiveMs,
                topSlices = inspectedDay.categorySlices.take(3),
                lang = lang,
                isDark = isDark,
                onOpen = { onSelectDate(inspectedDay.dateIso) },
            )
        }
    }
}

/**
 * Compact 7-column calendar grid displaying day numbers, heat tints, and thin category color strips
 * (no cramped duration labels inside cells, safe at font_scale = 1.3), paired with an interactive
 * selected-day summary bar below.
 */
@Composable
fun MonthCalendarGrid(
    days: List<MonthDayCell>,
    todayIso: String,
    lang: Language,
    isDark: Boolean,
    onOpenDay: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalSqrnColors.current
    val s = remember(lang) { sqrnStrings(lang) }
    val sortedDays = remember(days) { days.sortedBy { it.dayOfMonth } }

    var selectedIso by remember(sortedDays, todayIso) {
        val initial = sortedDays.firstOrNull { it.dateIso == todayIso }?.dateIso
            ?: sortedDays.maxByOrNull { it.uniqueActiveMs }?.takeIf { it.uniqueActiveMs > 0L }?.dateIso
            ?: sortedDays.firstOrNull()?.dateIso
        mutableStateOf(initial)
    }
    val selectedCell = remember(sortedDays, selectedIso) {
        sortedDays.firstOrNull { it.dateIso == selectedIso }
    }

    val gridSlots = remember(sortedDays) {
        if (sortedDays.isEmpty()) {
            emptyList<MonthDayCell?>()
        } else {
            val leadingBlanks = (sortedDays.first().weekday - 1).coerceIn(0, 6)
            val list = MutableList<MonthDayCell?>(leadingBlanks) { null }
            list.addAll(sortedDays)
            val trailing = (7 - (list.size % 7)) % 7
            repeat(trailing) { list.add(null) }
            list
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Weekday header row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            s.weekdaysShort.forEach { dayLabel ->
                Text(
                    text = dayLabel,
                    color = palette.ink3,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // Calendar rows (every cell >=48dp tall)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            gridSlots.chunked(7).forEach { weekRow ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    weekRow.forEach { cell ->
                        if (cell == null) {
                            Spacer(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                            )
                        } else {
                            val isSelected = cell.dateIso == selectedIso
                            val isToday = cell.dateIso == todayIso
                            val cellShape = RoundedCornerShape(10.dp)
                            val heatBg = heatLevelColor(cell.heatLevel, palette.brand, palette.surface2, isDark)
                            val borderColor = when {
                                isSelected -> palette.brand
                                isToday -> palette.ink2.copy(alpha = 0.65f)
                                else -> palette.line
                            }
                            val borderWidth = if (isSelected) 2.dp else if (isToday) 1.5.dp else 0.75.dp

                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(cellShape)
                                    .background(heatBg)
                                    .border(width = borderWidth, color = borderColor, shape = cellShape)
                                    .clickable(role = Role.Button) {
                                        if (isSelected) {
                                            onOpenDay(cell.dateIso)
                                        } else {
                                            selectedIso = cell.dateIso
                                        }
                                    }
                                    .padding(horizontal = 4.dp, vertical = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = cell.dayOfMonth.toString(),
                                    color = if (cell.heatLevel >= 3 && !isDark) {
                                        palette.ink
                                    } else if (cell.uniqueActiveMs > 0L || isToday || isSelected) {
                                        palette.ink
                                    } else {
                                        palette.ink3
                                    },
                                    fontSize = 13.sp,
                                    fontWeight = if (isToday || isSelected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false,
                                    style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                                )

                                // Thin proportional category color strip (no cramped text)
                                val stripSlices = cell.categoryStrip.filter { it.durationMs > 0L }.take(4)
                                if (stripSlices.isNotEmpty() && cell.uniqueActiveMs > 0L) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(4.dp)
                                            .clip(RoundedCornerShape(99.dp)),
                                        horizontalArrangement = Arrangement.spacedBy(1.dp),
                                    ) {
                                        stripSlices.forEach { slice ->
                                            Box(
                                                modifier = Modifier
                                                    .weight(slice.share.coerceAtLeast(0.08f))
                                                    .fillMaxHeight()
                                                    .background(slice.resolveColor(isDark)),
                                            )
                                        }
                                    }
                                } else {
                                    Spacer(modifier = Modifier.height(4.dp))
                                }
                            }
                        }
                    }
                }
            }
        }

        // Interactive selected-day summary bar
        if (selectedCell != null) {
            DayInspectStrip(
                dateIso = selectedCell.dateIso,
                durationMs = selectedCell.uniqueActiveMs,
                topSlices = selectedCell.categoryStrip.take(3),
                lang = lang,
                isDark = isDark,
                onOpen = { onOpenDay(selectedCell.dateIso) },
            )
        }
    }
}

private data class HeatmapWeekColumn(
    val days: List<YearGridDay?>, // Always 7 items: index 0=Mon..6=Sun
    val monthHeader: Int?, // 1..12 if this column starts a new month
)

/**
 * Year overview: horizontally scrollable 52-week contribution heatmap (auto-scrolled to current/latest
 * month), 12-month stacked capsule bar chart, and compact annual metrics card.
 */
@Composable
fun YearHeatmapGrid(
    stats: YearStats,
    lang: Language,
    isDark: Boolean,
    onSelectDate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalSqrnColors.current
    val s = remember(lang) { sqrnStrings(lang) }

    val weekColumns = remember(stats.year, stats.gridDays) {
        buildYearHeatmapColumns(stats.year, stats.gridDays)
    }

    var selectedDay by remember(stats.year, stats.gridDays) {
        val today = LocalDate.now().toString()
        val initial = stats.gridDays.firstOrNull { it.dateIso == today }
            ?: stats.gridDays.lastOrNull { it.uniqueActiveMs > 0L }
            ?: stats.gridDays.lastOrNull()
        mutableStateOf(initial)
    }

    val scrollState = rememberScrollState()
    val density = LocalDensity.current
    val cellSize = 14.dp
    val cellGap = 3.dp
    val columnStepPx = with(density) { (cellSize + cellGap).toPx() }
    var autoScrolledForYear by remember(stats.year) { mutableStateOf(false) }

    // Auto-scroll to current month (or latest active month for past years) once layout measures
    LaunchedEffect(stats.year, weekColumns.size, scrollState.maxValue) {
        if (autoScrolledForYear || weekColumns.isEmpty() || scrollState.maxValue <= 0) return@LaunchedEffect
        val now = LocalDate.now()
        val targetWeekIdx = if (stats.year == now.year) {
            val todayIso = now.toString()
            weekColumns.indexOfFirst { col -> col.days.any { it?.dateIso == todayIso } }
                .takeIf { it >= 0 }
                ?: weekColumns.lastIndex
        } else {
            weekColumns.indexOfLast { col -> col.days.any { (it?.uniqueActiveMs ?: 0L) > 0L } }
                .takeIf { it >= 0 }
                ?: weekColumns.lastIndex
        }
        val targetPx = ((targetWeekIdx - 12).coerceAtLeast(0) * columnStepPx).roundToInt()
        scrollState.scrollTo(targetPx.coerceIn(0, scrollState.maxValue))
        autoScrolledForYear = true
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. 52-week contribution heatmap card
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = palette.surface,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, palette.line, RoundedCornerShape(20.dp)),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "${stats.year}",
                        color = palette.ink,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    // Heat scale legend
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = s.less,
                            color = palette.ink3,
                            fontSize = 11.sp,
                        )
                        for (lvl in 0..4) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(heatLevelColor(lvl, palette.brand, palette.surface2, isDark)),
                            )
                        }
                        Text(
                            text = s.more,
                            color = palette.ink3,
                            fontSize = 11.sp,
                        )
                    }
                }

                // Weekday rail + scrollable week columns
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    // Narrow weekday rail aligned with 7 rows
                    Column(
                        modifier = Modifier.padding(end = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(cellGap),
                    ) {
                        // Spacer matching month header row
                        Spacer(modifier = Modifier.height(16.dp))
                        for (rowIdx in 0..6) {
                            Box(
                                modifier = Modifier.height(cellSize),
                                contentAlignment = Alignment.CenterEnd,
                            ) {
                                if (rowIdx == 0 || rowIdx == 2 || rowIdx == 4 || rowIdx == 6) {
                                    Text(
                                        text = s.weekdaysNarrow.getOrElse(rowIdx) { "" },
                                        color = palette.ink3,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(scrollState),
                        horizontalArrangement = Arrangement.spacedBy(cellGap),
                    ) {
                        weekColumns.forEach { col ->
                            Column(
                                verticalArrangement = Arrangement.spacedBy(cellGap),
                                horizontalAlignment = Alignment.Start,
                            ) {
                                Box(
                                    modifier = Modifier.height(16.dp),
                                    contentAlignment = Alignment.BottomStart,
                                ) {
                                    if (col.monthHeader != null) {
                                        Text(
                                            text = s.monthsShort.getOrElse(col.monthHeader - 1) { "" },
                                            color = palette.ink3,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }

                                col.days.forEach { day ->
                                    if (day == null) {
                                        Spacer(modifier = Modifier.size(cellSize))
                                    } else {
                                        val isSelected = selectedDay?.dateIso == day.dateIso
                                        val bg = heatLevelColor(day.heatLevel, palette.brand, palette.surface2, isDark)
                                        val shape = RoundedCornerShape(3.5.dp)
                                        Box(
                                            modifier = Modifier
                                                .size(cellSize)
                                                .clip(shape)
                                                .background(bg)
                                                .then(
                                                    if (isSelected) {
                                                        Modifier.border(1.5.dp, palette.ink, shape)
                                                    } else {
                                                        Modifier
                                                    },
                                                )
                                                .clickable(role = Role.Button) {
                                                    selectedDay = day
                                                },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Selected heatmap day action bar
                val currentSelected = selectedDay
                if (currentSelected != null) {
                    DayInspectStrip(
                        dateIso = currentSelected.dateIso,
                        durationMs = currentSelected.uniqueActiveMs,
                        topSlices = emptyList(),
                        lang = lang,
                        isDark = isDark,
                        onOpen = { onSelectDate(currentSelected.dateIso) },
                    )
                }
            }
        }

        // 2. 12-month stacked capsule bar chart card
        YearMonthlyBarsCard(
            monthlyBars = stats.monthlyBars,
            lang = lang,
            isDark = isDark,
        )

        // 3. Compact annual metrics card (2x2 grid)
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = palette.surface,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, palette.line, RoundedCornerShape(20.dp)),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AnnualMetricTile(
                        label = s.total,
                        value = fmtDuration(stats.totalUniqueActiveMs, lang),
                        accent = palette.brand,
                        modifier = Modifier.weight(1f),
                    )
                    AnnualMetricTile(
                        label = "${s.avgShort} ${s.perDay}",
                        value = fmtDuration(stats.dailyAvgMs, lang),
                        accent = palette.ink,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AnnualMetricTile(
                        label = s.daysUnder4h,
                        value = "${stats.daysUnder4h} / ${stats.activeDays}",
                        accent = palette.ok,
                        modifier = Modifier.weight(1f),
                    )
                    AnnualMetricTile(
                        label = s.topApp,
                        value = stats.topAppName?.takeIf { it.isNotBlank() } ?: "—",
                        accent = palette.ink,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun YearMonthlyBarsCard(
    monthlyBars: List<YearMonthBar>,
    lang: Language,
    isDark: Boolean,
) {
    val palette = LocalSqrnColors.current
    val s = remember(lang) { sqrnStrings(lang) }
    val barsByMonth = remember(monthlyBars) {
        val map = monthlyBars.associateBy { it.month }
        (1..12).map { m ->
            map[m] ?: YearMonthBar(month = m, uniqueActiveMs = 0L, categorySlices = emptyList())
        }
    }
    var selectedMonth by remember(barsByMonth) {
        mutableStateOf(
            barsByMonth.maxByOrNull { it.uniqueActiveMs }
                ?.takeIf { it.uniqueActiveMs > 0L }
                ?.month
                ?: LocalDate.now().monthValue,
        )
    }
    val selectedBar = remember(barsByMonth, selectedMonth) {
        barsByMonth.firstOrNull { it.month == selectedMonth }
    }
    val maxMonthMs = remember(barsByMonth) {
        (barsByMonth.maxOfOrNull { it.uniqueActiveMs } ?: 0L).coerceAtLeast(3_600_000L)
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = palette.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, palette.line, RoundedCornerShape(20.dp)),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header with selected month readout
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = selectedBar?.let { s.monthsFull.getOrElse(it.month - 1) { "" } } ?: s.periodYear,
                    color = palette.ink,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = fmtDuration(selectedBar?.uniqueActiveMs ?: 0L, lang),
                    color = palette.brand,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(126.dp),
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val chartH = size.height
                    val colW = size.width / 12f
                    val barW = (colW * 0.58f).coerceIn(8.dp.toPx(), 18.dp.toPx())
                    val cornerPx = (barW * 0.42f).coerceAtMost(7.dp.toPx())
                    val segGapPx = 1.5.dp.toPx()

                    drawLine(
                        color = palette.line,
                        start = Offset(0f, chartH),
                        end = Offset(size.width, chartH),
                        strokeWidth = 1.dp.toPx(),
                    )
                    drawLine(
                        color = palette.line,
                        start = Offset(0f, chartH * 0.5f),
                        end = Offset(size.width, chartH * 0.5f),
                        strokeWidth = 1.dp.toPx(),
                    )

                    barsByMonth.forEachIndexed { idx, bar ->
                        val left = idx * colW + (colW - barW) / 2f
                        val isSel = bar.month == selectedMonth
                        if (isSel) {
                            drawRoundRect(
                                color = palette.brand.copy(alpha = if (isDark) 0.11f else 0.08f),
                                topLeft = Offset(idx * colW + 1.dp.toPx(), 0f),
                                size = Size((colW - 2.dp.toPx()).coerceAtLeast(0f), chartH),
                                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                            )
                        }

                        if (bar.uniqueActiveMs <= 0L) {
                            drawRoundRect(
                                color = palette.surface3,
                                topLeft = Offset(left, chartH - 3.dp.toPx()),
                                size = Size(barW, 3.dp.toPx()),
                                cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
                            )
                            return@forEachIndexed
                        }

                        val totalH = ((bar.uniqueActiveMs.toFloat() / maxMonthMs.toFloat()) * (chartH - 4.dp.toPx()))
                            .coerceIn(6.dp.toPx(), chartH - 4.dp.toPx())
                        val slices = bar.categorySlices.filter { it.durationMs > 0L }
                        if (slices.isEmpty()) {
                            drawRoundRect(
                                color = palette.brand.copy(alpha = if (isSel) 0.92f else 0.68f),
                                topLeft = Offset(left, chartH - totalH),
                                size = Size(barW, totalH),
                                cornerRadius = CornerRadius(cornerPx, cornerPx),
                            )
                        } else {
                            val sumMs = slices.sumOf { it.durationMs }.coerceAtLeast(1L)
                            val usableH = (totalH - segGapPx * (slices.size - 1)).coerceAtLeast(4.dp.toPx())
                            var bottomY = chartH
                            slices.forEachIndexed { sIdx, slice ->
                                val segH = ((slice.durationMs.toFloat() / sumMs.toFloat()) * usableH)
                                    .coerceAtLeast(2.dp.toPx())
                                val topY = (bottomY - segH).coerceAtLeast(0f)
                                val h = (bottomY - topY).coerceAtLeast(2.dp.toPx())
                                val r = if (sIdx == 0 || sIdx == slices.lastIndex) cornerPx * 0.7f else 2.dp.toPx()
                                drawRoundRect(
                                    color = slice.resolveColor(isDark).copy(alpha = if (isSel) 0.94f else 0.72f),
                                    topLeft = Offset(left, topY),
                                    size = Size(barW, h),
                                    cornerRadius = CornerRadius(r, r),
                                )
                                bottomY = topY - segGapPx
                            }
                        }
                    }
                }

                // Tappable month columns
                Row(modifier = Modifier.fillMaxSize()) {
                    barsByMonth.forEach { bar ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clickable(role = Role.Button) { selectedMonth = bar.month },
                        )
                    }
                }
            }

            // Month narrow labels (safe at font_scale = 1.3)
            Row(modifier = Modifier.fillMaxWidth()) {
                barsByMonth.forEach { bar ->
                    val isSel = bar.month == selectedMonth
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 36.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isSel) palette.surface2 else Color.Transparent)
                            .clickable(role = Role.Button) { selectedMonth = bar.month },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = s.monthsNarrow.getOrElse(bar.month - 1) { "" },
                            color = if (isSel) palette.ink else palette.ink3,
                            fontSize = 11.sp,
                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AnnualMetricTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val palette = LocalSqrnColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(palette.surface2)
            .border(0.75.dp, palette.line, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = label,
            color = palette.ink3,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            color = accent,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
        )
    }
}

@Composable
private fun DayInspectStrip(
    dateIso: String,
    durationMs: Long,
    topSlices: List<DonutSlice>,
    lang: Language,
    isDark: Boolean,
    onOpen: () -> Unit,
) {
    val palette = LocalSqrnColors.current
    val s = remember(lang) { sqrnStrings(lang) }
    val dateLabel = remember(dateIso, lang) { formatShortIsoDate(dateIso, lang) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(palette.surface2)
            .border(0.75.dp, palette.line, RoundedCornerShape(14.dp))
            .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = dateLabel,
                color = palette.ink2,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = fmtDuration(durationMs, lang),
                    color = palette.ink,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                )
                if (topSlices.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        topSlices.forEach { slice ->
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(slice.resolveColor(isDark)),
                            )
                        }
                    }
                }
            }
        }

        FilledTonalButton(
            onClick = onOpen,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Text(
                text = s.openDay,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
            Spacer(modifier = Modifier.width(2.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

private fun heatLevelColor(
    level: Int,
    brand: Color,
    surface2: Color,
    isDark: Boolean,
): Color = when (level.coerceIn(0, 4)) {
    0 -> if (isDark) surface2.copy(alpha = 0.65f) else surface2
    1 -> brand.copy(alpha = if (isDark) 0.22f else 0.14f)
    2 -> brand.copy(alpha = if (isDark) 0.40f else 0.28f)
    3 -> brand.copy(alpha = if (isDark) 0.62f else 0.46f)
    else -> brand.copy(alpha = if (isDark) 0.88f else 0.72f)
}

private fun buildYearHeatmapColumns(
    year: Int,
    gridDays: List<YearGridDay>,
): List<HeatmapWeekColumn> {
    val byIso = gridDays.associateBy { it.dateIso }
    val jan1 = LocalDate.of(year, 1, 1)
    val dec31 = LocalDate.of(year, 12, 31)
    val leadingBlanks = (jan1.dayOfWeek.value - 1).coerceIn(0, 6)

    val allSlots = mutableListOf<YearGridDay?>()
    repeat(leadingBlanks) { allSlots.add(null) }

    var cursor = jan1
    while (!cursor.isAfter(dec31)) {
        val iso = cursor.toString()
        allSlots.add(byIso[iso] ?: YearGridDay(dateIso = iso, uniqueActiveMs = 0L, heatLevel = 0))
        cursor = cursor.plusDays(1)
    }

    val trailing = (7 - (allSlots.size % 7)) % 7
    repeat(trailing) { allSlots.add(null) }

    val seenMonths = mutableSetOf<Int>()
    return allSlots.chunked(7).map { week ->
        var headerMonth: Int? = null
        for (day in week) {
            if (day != null) {
                val parsed = runCatching { LocalDate.parse(day.dateIso) }.getOrNull()
                if (parsed != null && parsed.dayOfMonth <= 7 && seenMonths.add(parsed.monthValue)) {
                    headerMonth = parsed.monthValue
                    break
                }
            }
        }
        HeatmapWeekColumn(days = week, monthHeader = headerMonth)
    }
}

private fun formatShortIsoDate(iso: String, lang: Language): String {
    val parsed = runCatching { LocalDate.parse(iso) }.getOrNull() ?: return iso
    val s = sqrnStrings(lang)
    val dow = s.weekdaysShort.getOrElse((parsed.dayOfWeek.value - 1).coerceIn(0, 6)) { "" }
    val mon = s.monthsShort.getOrElse((parsed.monthValue - 1).coerceIn(0, 11)) { "" }
    return if (lang == Language.RU) {
        "$dow, ${parsed.dayOfMonth} $mon"
    } else {
        "$dow, $mon ${parsed.dayOfMonth}"
    }
}
