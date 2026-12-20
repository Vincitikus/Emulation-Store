package com.vincitikus.emulationstore.ui.components

import android.annotation.SuppressLint
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.VideogameAsset
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vincitikus.emulationstore.data.systems.DeviceKind
import com.vincitikus.emulationstore.data.systems.SystemCatalog
import com.vincitikus.emulationstore.data.systems.SystemInfo
import com.vincitikus.emulationstore.ui.theme.Neon

/** Visual identity of a platform: label, colour and device shape. */
data class SystemLook(val short: String, val color: Color, val kind: DeviceKind, val info: SystemInfo?)

fun systemLook(slug: String, fsSlug: String, name: String): SystemLook {
    val info = SystemCatalog.find(slug, fsSlug)
    return SystemLook(
        short = info?.short ?: SystemCatalog.fallbackShort(name),
        color = info?.let { Color(it.color) } ?: Neon.Cyan,
        kind = info?.kind ?: DeviceKind.Other,
        info = info,
    )
}

/**
 * A system's icon. Uses a bundled image named `sys_<slug>` when the APK ships one,
 * otherwise draws a neon badge from the device shape and short name.
 */
@SuppressLint("DiscouragedApi")
@Composable
fun SystemIcon(look: SystemLook, slug: String, size: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val resId = remember(slug, look.info) {
        val key = (look.info?.slug ?: slug).replace('-', '_').lowercase()
        context.resources.getIdentifier("sys_$key", "drawable", context.packageName)
    }
    if (resId != 0) {
        Image(painterResource(resId), contentDescription = look.short, modifier = modifier.size(size))
        return
    }
    val shape = RoundedCornerShape(size * 0.22f)
    Box(
        modifier
            .size(size)
            .background(Brush.verticalGradient(listOf(look.color.copy(alpha = 0.22f), Neon.Panel)), shape)
            .border(1.5.dp, look.color.copy(alpha = 0.8f), shape),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(size * 0.08f)) {
            Icon(kindIcon(look.kind), contentDescription = null, tint = look.color, modifier = Modifier.size(size * 0.42f))
            Text(
                look.short,
                maxLines = 1,
                style = TextStyle(
                    color = Color.White,
                    fontWeight = FontWeight.Black,
                    fontSize = (size.value * if (look.short.length > 4) 0.15f else 0.19f).sp,
                    shadow = Shadow(look.color, blurRadius = 12f),
                ),
            )
        }
    }
}

/** A big neon wordmark for the home carousel. */
@Composable
fun SystemWordmark(look: SystemLook, name: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            look.short,
            maxLines = 1,
            style = TextStyle(
                color = Color.White, fontWeight = FontWeight.Black, fontSize = 64.sp, letterSpacing = 2.sp,
                shadow = Shadow(look.color, blurRadius = 36f),
            ),
        )
        Text(
            name.uppercase(),
            maxLines = 1,
            style = TextStyle(color = look.color, fontWeight = FontWeight.Bold, fontSize = 14.sp, letterSpacing = 4.sp),
        )
    }
}

private fun kindIcon(kind: DeviceKind) = when (kind) {
    DeviceKind.Console -> Icons.Filled.SportsEsports
    DeviceKind.Handheld -> Icons.Filled.VideogameAsset
    DeviceKind.Disc -> Icons.Filled.Album
    DeviceKind.Computer -> Icons.Filled.Computer
    DeviceKind.Arcade -> Icons.Filled.Gamepad
    DeviceKind.Other -> Icons.Filled.SmartToy
}
