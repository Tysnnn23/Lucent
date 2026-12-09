package app.lucent.launcher.ui

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import app.lucent.launcher.R

private fun inter(weight: FontWeight) = Font(
    resId = R.font.inter,
    weight = weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
)

/** Inter (SIL Open Font License), bundled as a single variable font. */
val Inter = FontFamily(inter(FontWeight.Normal), inter(FontWeight.Medium), inter(FontWeight.SemiBold))

@Immutable
data class LucentColors(
    /** Text and glyphs drawn on glass. */
    val onGlass: Color,
    val onGlassMuted: Color,
    val accent: Color,
    val controlTrack: Color,
    val controlThumb: Color,
)

val DarkLucentColors = LucentColors(
    onGlass = Color.White,
    onGlassMuted = Color.White.copy(alpha = 0.62f),
    accent = Color(0xFF4C9BFF),
    controlTrack = Color.White.copy(alpha = 0.18f),
    controlThumb = Color.White,
)

val LightLucentColors = LucentColors(
    onGlass = Color(0xFF101014),
    onGlassMuted = Color(0xFF101014).copy(alpha = 0.6f),
    accent = Color(0xFF1F7AF5),
    controlTrack = Color.Black.copy(alpha = 0.14f),
    controlThumb = Color.White,
)

val LocalLucentColors = staticCompositionLocalOf { DarkLucentColors }

object LucentType {
    /** Icon captions sit directly on the wallpaper, so they carry their own soft shadow. */
    val iconLabel = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 15.sp,
        color = Color.White,
        textAlign = TextAlign.Center,
        shadow = Shadow(color = Color.Black.copy(alpha = 0.45f), offset = Offset(0f, 1f), blurRadius = 4f),
    )

    /** The same caption for a bright wallpaper: dark ink, with a pale halo instead of a shadow. */
    val iconLabelDark = iconLabel.copy(
        color = Color(0xFF16161A),
        shadow = Shadow(color = Color.White.copy(alpha = 0.55f), offset = Offset.Zero, blurRadius = 5f),
    )

    /** The one large line of a first screen. */
    val display = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 35.sp)

    val title = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 24.sp)

    val body = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 20.sp)

    val bodyStrong = body.copy(fontWeight = FontWeight.Medium)

    val caption = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp)

    /** Tabular figures so live numbers do not jitter sideways. */
    val meter = caption.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum")

    /** The folder's name over a bright wallpaper. */
    val folderTitleDark: TextStyle
        get() = folderTitle.copy(
            color = Color(0xFF16161A),
            shadow = Shadow(color = Color.White.copy(alpha = 0.5f), offset = Offset.Zero, blurRadius = 8f),
        )

    val folderTitle = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.SemiBold,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        color = Color.White,
        textAlign = TextAlign.Center,
        shadow = Shadow(color = Color.Black.copy(alpha = 0.35f), offset = Offset(0f, 1f), blurRadius = 8f),
    )
}
