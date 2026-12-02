package dev.sqrn.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.TrackChanges
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

val CATEGORY_ICON_KEYS: List<String> = listOf(
    "cat_dev",
    "cat_study",
    "cat_work",
    "cat_comm",
    "cat_social",
    "cat_ent",
    "cat_games",
    "cat_read",
    "cat_browse",
    "cat_faith",
    "cat_create",
    "cat_util",
    "cat_none",
    "cat_music",
    "cat_fitness",
    "cat_finance",
    "cat_shop",
    "cat_media",
    "cat_plan",
    "cat_health",
    "cat_break",
    "cat_rocket",
    "cat_terminal",
    "cat_notes",
    "cat_flame",
    "cat_folder",
    "cat_shield",
    "cat_target",
)

fun categoryIconVector(iconKey: String?): ImageVector = when (iconKey) {
    "cat_dev" -> Icons.Rounded.Code
    "cat_study" -> Icons.Rounded.School
    "cat_work" -> Icons.Rounded.Work
    "cat_comm" -> Icons.Rounded.Forum
    "cat_social" -> Icons.Rounded.Groups
    "cat_ent" -> Icons.Rounded.PlayCircle
    "cat_games" -> Icons.Rounded.SportsEsports
    "cat_read" -> Icons.Rounded.Book
    "cat_browse" -> Icons.Rounded.Public
    "cat_faith" -> Icons.Rounded.NightsStay
    "cat_create" -> Icons.Rounded.Palette
    "cat_util" -> Icons.Rounded.Build
    "cat_none" -> Icons.Rounded.Category
    "cat_music" -> Icons.Rounded.MusicNote
    "cat_fitness" -> Icons.Rounded.FitnessCenter
    "cat_finance" -> Icons.Rounded.AccountBalanceWallet
    "cat_shop" -> Icons.Rounded.ShoppingBag
    "cat_media" -> Icons.Rounded.Movie
    "cat_plan" -> Icons.Rounded.CalendarToday
    "cat_health" -> Icons.Rounded.Favorite
    "cat_break" -> Icons.Rounded.LocalCafe
    "cat_rocket" -> Icons.Rounded.RocketLaunch
    "cat_terminal" -> Icons.Rounded.Terminal
    "cat_notes" -> Icons.Rounded.Description
    "cat_flame" -> Icons.Rounded.LocalFireDepartment
    "cat_folder" -> Icons.Rounded.Folder
    "cat_shield" -> Icons.Rounded.Shield
    "cat_target" -> Icons.Rounded.TrackChanges
    else -> Icons.Rounded.Category
}

@Composable
fun CategoryBadge(
    iconKey: String,
    color: Color,
    size: Dp = 36.dp,
    modifier: Modifier = Modifier,
) {
    val radius = (size.value * 0.28f).coerceIn(8f, 14f).dp
    val shape = RoundedCornerShape(radius)
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(color.copy(alpha = 0.16f))
            .border(width = 1.dp, color = color.copy(alpha = 0.34f), shape = shape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = categoryIconVector(iconKey),
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(size * 0.54f),
        )
    }
}
