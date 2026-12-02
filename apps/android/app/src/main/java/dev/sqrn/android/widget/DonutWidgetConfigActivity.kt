package dev.sqrn.android.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sqrn.android.data.model.AppUsageRow
import dev.sqrn.android.data.model.DayStats
import dev.sqrn.android.data.model.DonutSlice
import dev.sqrn.android.data.model.GroupBy
import dev.sqrn.android.data.model.Language
import dev.sqrn.android.data.model.Platform
import dev.sqrn.android.data.model.UiPreferencesModel
import dev.sqrn.android.data.repo.SqrnRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

class DonutWidgetConfigActivity : ComponentActivity() {

    private var appWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        setResult(Activity.RESULT_CANCELED)

        appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        val initialStyle = DonutWidgetPrefs.load(this, appWidgetId)

        setContent {
            DonutWidgetConfigScreen(
                appWidgetId = appWidgetId,
                initialStyle = initialStyle,
                onCancel = { finish() },
                onSaved = { widgetId ->
                    val resultIntent = Intent().apply {
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                    }
                    setResult(Activity.RESULT_OK, resultIntent)
                    finish()
                },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DonutWidgetConfigScreen(
    appWidgetId: Int,
    initialStyle: DonutWidgetStyle,
    onCancel: () -> Unit,
    onSaved: (Int) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var style by remember { mutableStateOf(initialStyle) }
    var hexInput by remember { mutableStateOf(initialStyle.bgColorHex) }
    var prefs by remember { mutableStateOf(UiPreferencesModel()) }
    var previewStats by remember { mutableStateOf(sampleDonutPreviewStats()) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val repo = SqrnRepository.getInstance(context.applicationContext)
            repo.initialize()
            runCatching { repo.refreshUsageStats() }
            val (loadedStats, loadedPrefs) = repo.getTodaySnapshotForWidgets()
            withContext(Dispatchers.Main) {
                prefs = loadedPrefs
                if (loadedStats.apps.isNotEmpty() || loadedStats.uniqueActiveMs > 0L) {
                    previewStats = loadedStats
                }
            }
        }
    }

    val isDark = DonutBitmapRenderer.isDarkTheme(context, prefs.theme)
    val isRu = prefs.language == Language.RU

    val colorScheme = if (isDark) {
        darkColorScheme(
            primary = Color(0xFF7C6CF6),
            onPrimary = Color.White,
            background = Color(0xFF090A0D),
            surface = Color(0xFF13151B),
            surfaceVariant = Color(0xFF1C202B),
            onBackground = Color(0xFFF5F7FC),
            onSurface = Color(0xFFF5F7FC),
            onSurfaceVariant = Color(0xFF9AA3B8),
            outline = Color(0xFF2B3142),
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF6455E6),
            onPrimary = Color.White,
            background = Color(0xFFF3F5FA),
            surface = Color(0xFFFFFFFF),
            surfaceVariant = Color(0xFFEAEFF7),
            onBackground = Color(0xFF11131A),
            onSurface = Color(0xFF11131A),
            onSurfaceVariant = Color(0xFF555D70),
            outline = Color(0xFFD6DCE8),
        )
    }

    MaterialTheme(colorScheme = colorScheme) {
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .imePadding(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                ) {
                    Text(
                        text = if (isRu) "Настройка виджета Диаграммы" else "Configure Donut Widget",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (isRu) {
                            "Группировка, прозрачность стекла, оттенок фона и контраст"
                        } else {
                            "Grouping, glass opacity, background tint and contrast"
                        },
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            bottomBar = {
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    tonalElevation = 2.dp,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedButton(
                            onClick = onCancel,
                            enabled = !saving,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 50.dp),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        ) {
                            Text(
                                text = if (isRu) "Отмена" else "Cancel",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        Button(
                            onClick = {
                                if (saving) return@Button
                                saving = true
                                val finalStyle = style.copy(
                                    bgColorHex = Top3WidgetPrefs.normalizeHex(
                                        style.bgColorHex,
                                        DonutWidgetPrefs.DEFAULT_BG_HEX,
                                    ),
                                )
                                DonutWidgetPrefs.save(context.applicationContext, appWidgetId, finalStyle)
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        runCatching {
                                            DonutWidgetProvider.updateSingleWidget(
                                                context.applicationContext,
                                                appWidgetId,
                                            )
                                        }
                                    }
                                    onSaved(appWidgetId)
                                }
                            },
                            enabled = !saving,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 50.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = Color.White,
                            ),
                        ) {
                            Text(
                                text = if (isRu) "Сохранить" else "Save",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Live Wallpaper Preview Stage (4x2 wide)
                DonutWallpaperPreviewCard(
                    style = style,
                    dayStats = previewStats,
                    prefs = prefs,
                    isRu = isRu,
                )

                // Grouping Card (By Categories | By Apps)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = if (isRu) "Группировка диаграммы" else "Donut grouping",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        val groupOptions = listOf(
                            GroupBy.CATEGORY to if (isRu) "Категории" else "Categories",
                            GroupBy.APP to if (isRu) "Приложения" else "Apps",
                        )
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            groupOptions.forEachIndexed { idx, (mode, label) ->
                                SegmentedButton(
                                    selected = style.groupBy == mode,
                                    onClick = { style = style.copy(groupBy = mode) },
                                    shape = SegmentedButtonDefaults.itemShape(
                                        index = idx,
                                        count = groupOptions.size,
                                    ),
                                    icon = {},
                                    colors = SegmentedButtonDefaults.colors(
                                        activeContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                                        activeContentColor = MaterialTheme.colorScheme.primary,
                                        activeBorderColor = MaterialTheme.colorScheme.primary,
                                        inactiveContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                        inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        inactiveBorderColor = MaterialTheme.colorScheme.outline,
                                    ),
                                ) {
                                    Text(
                                        text = label,
                                        fontSize = 14.sp,
                                        fontWeight = if (style.groupBy == mode) FontWeight.SemiBold else FontWeight.Medium,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }

                // Opacity Control Card
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (isRu) "Непрозрачность фона" else "Background opacity",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "${(style.opacity * 100f).roundToInt()}%",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Slider(
                            value = style.opacity,
                            onValueChange = { value ->
                                style = style.copy(opacity = value.coerceIn(0f, 1f))
                            },
                            valueRange = 0f..1f,
                            modifier = Modifier.fillMaxWidth(),
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = if (isRu) "0% Прозрачный" else "0% Clear",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = if (isRu) "100% Сплошной" else "100% Solid",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // Background Color Swatches + Custom Hex Card
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = if (isRu) "Цвет подложки" else "Background tint",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )

                        val rows = Top3WidgetPrefs.presets.chunked(3)
                        rows.forEach { rowPresets ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                rowPresets.forEach { preset ->
                                    val selected = style.bgColorHex.equals(preset.hex, ignoreCase = true)
                                    DonutColorPresetSwatch(
                                        preset = preset,
                                        selected = selected,
                                        isRu = isRu,
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            style = style.copy(bgColorHex = preset.hex)
                                            hexInput = preset.hex
                                        },
                                    )
                                }
                            }
                        }

                        val hexValid = Top3WidgetPrefs.isValidHex(hexInput)
                        val previewSwatchColor = Color(Top3WidgetPrefs.parseColorSafe(style.bgColorHex))
                        OutlinedTextField(
                            value = hexInput,
                            onValueChange = { raw ->
                                val cleaned = raw.uppercase().take(7)
                                hexInput = cleaned
                                if (Top3WidgetPrefs.isValidHex(cleaned)) {
                                    style = style.copy(bgColorHex = Top3WidgetPrefs.normalizeHex(cleaned))
                                }
                            },
                            singleLine = true,
                            isError = hexInput.isNotEmpty() && !hexValid,
                            label = {
                                Text(
                                    text = if (isRu) "Свой HEX (#RRGGBB)" else "Custom HEX (#RRGGBB)",
                                    fontSize = 13.sp,
                                )
                            },
                            leadingIcon = {
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(previewSwatchColor)
                                        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                            ),
                        )
                    }
                }

                // Auto-Contrast Switch Card
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .clickable {
                            style = style.copy(autoContrast = !style.autoContrast)
                        },
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 64.dp)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = if (isRu) "Автоконтраст текста" else "Auto-contrast text",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = if (isRu) {
                                    "Подбирает светлый или тёмный текст по яркости фона"
                                } else {
                                    "Automatically adapts text tone to background luminance"
                                },
                                fontSize = 12.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Switch(
                            checked = style.autoContrast,
                            onCheckedChange = { checked ->
                                style = style.copy(autoContrast = checked)
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun DonutWallpaperPreviewCard(
    style: DonutWidgetStyle,
    dayStats: DayStats,
    prefs: UiPreferencesModel,
    isRu: Boolean,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val previewWidthDp = 312.dp
    val previewHeightDp = 162.dp
    val previewWidthPx = with(density) { previewWidthDp.roundToPx() }
    val previewHeightPx = with(density) { previewHeightDp.roundToPx() }

    val previewBitmap = remember(style, dayStats, prefs, previewWidthPx, previewHeightPx) {
        DonutBitmapRenderer.renderDonutWidgetBitmap(
            context = context,
            widthPx = previewWidthPx,
            heightPx = previewHeightPx,
            dayStats = dayStats,
            prefs = prefs,
            widgetStyle = style,
        )
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(216.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF1A173B),
                        Color(0xFF283E69),
                        Color(0xFF1E5A5C),
                        Color(0xFF2D2345),
                    ),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x889B7CFF), Color.Transparent),
                    center = Offset(size.width * 0.20f, size.height * 0.24f),
                    radius = size.minDimension * 0.65f,
                ),
                radius = size.minDimension * 0.65f,
                center = Offset(size.width * 0.20f, size.height * 0.24f),
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x7732D4A4), Color.Transparent),
                    center = Offset(size.width * 0.80f, size.height * 0.72f),
                    radius = size.minDimension * 0.58f,
                ),
                radius = size.minDimension * 0.58f,
                center = Offset(size.width * 0.80f, size.height * 0.72f),
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x55F4A261), Color.Transparent),
                    center = Offset(size.width * 0.76f, size.height * 0.20f),
                    radius = size.minDimension * 0.44f,
                ),
                radius = size.minDimension * 0.44f,
                center = Offset(size.width * 0.76f, size.height * 0.20f),
            )
        }

        Image(
            bitmap = previewBitmap.asImageBitmap(),
            contentDescription = if (isRu) "Предпросмотр виджета диаграммы" else "Donut widget live preview",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .padding(horizontal = 14.dp)
                .width(previewWidthDp)
                .height(previewHeightDp),
        )
    }
}

@Composable
private fun DonutColorPresetSwatch(
    preset: WidgetColorPreset,
    selected: Boolean,
    isRu: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val swatchInt = Top3WidgetPrefs.parseColorSafe(preset.hex)
    val swatchColor = Color(swatchInt)
    val isLightSwatch = DonutBitmapRenderer.relativeLuminance(swatchInt) > 0.45

    Surface(
        modifier = modifier
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (selected) 0.95f else 0.55f),
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(swatchColor)
                    .border(
                        width = 1.dp,
                        color = if (isLightSwatch) Color(0x44000000) else Color(0x44FFFFFF),
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    val checkColor = if (isLightSwatch) Color(0xFF11131A) else Color.White
                    Canvas(modifier = Modifier.size(12.dp)) {
                        val p1 = Offset(size.width * 0.16f, size.height * 0.52f)
                        val p2 = Offset(size.width * 0.42f, size.height * 0.78f)
                        val p3 = Offset(size.width * 0.86f, size.height * 0.24f)
                        drawLine(checkColor, p1, p2, strokeWidth = 2.2.dp.toPx(), cap = StrokeCap.Round)
                        drawLine(checkColor, p2, p3, strokeWidth = 2.2.dp.toPx(), cap = StrokeCap.Round)
                    }
                }
            }
            Text(
                text = if (isRu) preset.nameRu else preset.nameEn,
                fontSize = 12.5.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun sampleDonutPreviewStats(): DayStats {
    val totalMs = 24_120_000L // 6h 42m
    return DayStats(
        dateIso = "2026-01-01",
        groupBy = GroupBy.CATEGORY,
        uniqueActiveMs = totalMs,
        deviceTimeMs = emptyMap(),
        overlapMs = 0L,
        avg14dMs = null,
        deltaVs14dMs = null,
        donutSlices = listOf(
            DonutSlice("code", "Development", "#7C6CF6", "#5E4EE0", null, 10_200_000L, 0.42f),
            DonutSlice("social", "Communication", "#38BDF8", "#0284C7", null, 7_680_000L, 0.32f),
            DonutSlice("video", "Media", "#F59E0B", "#D97706", null, 4_200_000L, 0.17f),
            DonutSlice("study", "Study", "#34D399", "#059669", null, 2_040_000L, 0.09f),
        ),
        apps = listOf(
            AppUsageRow(
                appId = "sample.code",
                packageName = null,
                appName = "Android Studio",
                categoryId = "code",
                categoryName = "Development",
                colorDark = "#7C6CF6",
                colorLight = "#5E4EE0",
                customColor = null,
                durationMs = 10_200_000L,
                share = 0.42f,
                platforms = listOf(Platform.ANDROID),
            ),
            AppUsageRow(
                appId = "sample.telegram",
                packageName = null,
                appName = "Telegram",
                categoryId = "social",
                categoryName = "Communication",
                colorDark = "#38BDF8",
                colorLight = "#0284C7",
                customColor = null,
                durationMs = 7_680_000L,
                share = 0.32f,
                platforms = listOf(Platform.ANDROID),
            ),
            AppUsageRow(
                appId = "sample.youtube",
                packageName = null,
                appName = "YouTube",
                categoryId = "video",
                categoryName = "Media",
                colorDark = "#F59E0B",
                colorLight = "#D97706",
                customColor = null,
                durationMs = 4_200_000L,
                share = 0.17f,
                platforms = listOf(Platform.ANDROID),
            ),
            AppUsageRow(
                appId = "sample.obsidian",
                packageName = null,
                appName = "Obsidian",
                categoryId = "study",
                categoryName = "Study",
                colorDark = "#34D399",
                colorLight = "#059669",
                customColor = null,
                durationMs = 2_040_000L,
                share = 0.09f,
                platforms = listOf(Platform.ANDROID),
            ),
        ),
    )
}
