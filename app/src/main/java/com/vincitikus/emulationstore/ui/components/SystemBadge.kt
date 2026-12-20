package com.vincitikus.emulationstore.ui.components

import android.annotation.SuppressLint
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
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
 * The bundled console logo for a system (from Monochrome Gaming Logos by HVR88), or 0 when the
 * APK has none. Logos are white on transparent so they can be tinted.
 */
@SuppressLint("DiscouragedApi")
@Composable
fun rememberSystemLogo(look: SystemLook, slug: String): Int {
    val context = LocalContext.current
    return remember(slug, look.info) {
        val key = (look.info?.slug ?: slug).replace('-', '_').lowercase()
        context.resources.getIdentifier("sys_$key", "drawable", context.packageName)
    }
}

/**
 * A system's square icon: its console logo tinted in the system colour, or a neon badge with
 * the device shape and short name for systems without a bundled logo.
 */
@Composable
fun SystemIcon(look: SystemLook, slug: String, size: Dp, modifier: Modifier = Modifier) {
    val logo = rememberSystemLogo(look, slug)
    val shape = RoundedCornerShape(size * 0.22f)
    Box(
        modifier
            .size(size)
            .background(Brush.verticalGradient(listOf(look.color.copy(alpha = 0.22f), Neon.Panel)), shape)
            .border(1.5.dp, look.color.copy(alpha = 0.8f), shape),
        contentAlignment = Alignment.Center,
    ) {
        if (logo != 0) {
            Image(
                painterResource(logo), contentDescription = look.short,
                colorFilter = ColorFilter.tint(look.color),
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(size * 0.12f),
            )
            return@Box
        }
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

/** A big neon wordmark for the home carousel: the console logo with a glow, or its short name. */
@Composable
fun SystemWordmark(look: SystemLook, name: String, slug: String = "", modifier: Modifier = Modifier) {
    val logo = rememberSystemLogo(look, slug)
    if (logo != 0) {
        Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.height(110.dp).fillMaxWidth(0.6f), contentAlignment = Alignment.Center) {
            Image(
                painterResource(logo), null, colorFilter = ColorFilter.tint(look.color),
                contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().blur(18.dp, BlurredEdgeTreatment.Unbounded),
            )
            Image(
                painterResource(logo), name, colorFilter = ColorFilter.tint(Color.White.copy(alpha = 0.92f)),
                contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize(),
            )
        }
        Text(
            name.uppercase(), maxLines = 1, modifier = Modifier.padding(top = 10.dp),
            style = TextStyle(color = look.color, fontWeight = FontWeight.Bold, fontSize = 14.sp, letterSpacing = 4.sp),
        )
        }
        return
    }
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
