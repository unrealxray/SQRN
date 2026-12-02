package dev.sqrn.android.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sqrn.android.engine.AppInfoCache
import dev.sqrn.android.ui.theme.LocalSqrnColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

private val FallbackDarkAccents = listOf(
    Color(0xFF8B85FF),
    Color(0xFF34D399),
    Color(0xFF60A5FA),
    Color(0xFFF5B041),
    Color(0xFFF472B6),
    Color(0xFF2DD4BF),
    Color(0xFFA78BFA),
    Color(0xFFFB923C),
)

private val FallbackLightAccents = listOf(
    Color(0xFF5B54E8),
    Color(0xFF059669),
    Color(0xFF2563EB),
    Color(0xFFD97706),
    Color(0xFFDB2777),
    Color(0xFF0D9488),
    Color(0xFF7C3AED),
    Color(0xFFEA580C),
)

@Composable
fun AppIconImage(
    appId: String,
    packageName: String?,
    appName: String,
    appInfoCache: AppInfoCache,
    size: Dp = 36.dp,
    modifier: Modifier = Modifier,
) {
    val palette = LocalSqrnColors.current
    val radius = (size.value * 0.28f).coerceIn(8f, 14f).dp
    val shape = RoundedCornerShape(radius)

    val iconBitmap by produceState<Bitmap?>(
        initialValue = null,
        key1 = appId,
        key2 = packageName,
    ) {
        value = withContext(Dispatchers.IO) {
            appInfoCache.getIconBitmapForApp(
                appId = appId,
                packageName = packageName,
                sizePx = 96,
            )
        }
    }

    val safeBitmap = iconBitmap?.takeUnless { it.isRecycled }
    if (safeBitmap != null) {
        val imageBitmap = remember(safeBitmap) { safeBitmap.asImageBitmap() }
        Image(
            bitmap = imageBitmap,
            contentDescription = appName,
            contentScale = ContentScale.Crop,
            modifier = modifier
                .size(size)
                .clip(shape)
                .border(width = 0.75.dp, color = palette.line, shape = shape),
        )
    } else {
        val monogram = remember(appName, appId) { buildAppMonogram(appName, appId) }
        val accent = remember(appId, palette.isDark) {
            val accents = if (palette.isDark) FallbackDarkAccents else FallbackLightAccents
            accents[abs(appId.hashCode()) % accents.size]
        }
        val textSizeSp = (size.value * 0.34f).coerceIn(11f, 15f).sp

        Box(
            modifier = modifier
                .size(size)
                .clip(shape)
                .background(accent.copy(alpha = if (palette.isDark) 0.18f else 0.12f))
                .border(width = 1.dp, color = accent.copy(alpha = 0.34f), shape = shape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = monogram,
                color = accent,
                fontSize = textSizeSp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

private fun buildAppMonogram(appName: String, appId: String): String {
    val source = appName.trim().ifEmpty { appId.substringAfterLast('.').trim() }
    if (source.isEmpty()) return "?"
    val words = source.split(Regex("[\\s._-]+")).filter { it.isNotEmpty() }
    val raw = when {
        words.size >= 2 -> "${words[0].first()}${words[1].first()}"
        words.isNotEmpty() && words[0].length >= 2 -> words[0].substring(0, 2)
        else -> source.take(1)
    }
    return raw.uppercase()
}
