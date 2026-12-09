package app.lucent.launcher.home

import android.graphics.RuntimeShader
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import app.lucent.launcher.R
import app.lucent.launcher.data.LucentSettings
import app.lucent.launcher.glass.FrameReport
import app.lucent.launcher.glass.GlassQuality
import app.lucent.launcher.glass.GlassRole
import app.lucent.launcher.glass.LocalGlass
import app.lucent.launcher.glass.QualityMode
import app.lucent.launcher.glass.glass
import app.lucent.launcher.icons.IconShape
import app.lucent.launcher.motion.SpringValue
import app.lucent.launcher.motion.pressable
import app.lucent.launcher.ui.LocalLucentColors
import app.lucent.launcher.ui.LucentSegmented
import app.lucent.launcher.ui.LucentSlider
import app.lucent.launcher.ui.LucentSwitch
import app.lucent.launcher.ui.LucentType
import app.lucent.launcher.wallpaper.ShaderWallpaper
import app.lucent.launcher.wallpaper.Wallpaper
import com.kyant.shapes.RoundedRectangle
import java.util.Locale
import kotlin.math.roundToInt

private val SwatchSize = 52.dp
private val PanelShape = RoundedRectangle(30.dp)
private val ButtonShape = RoundedRectangle(22.dp)

/** Frames below this per second mean nothing is animating; the meter then reads "idle". */
private const val ACTIVE_FPS_THRESHOLD = 10

@Composable
private fun qualityName(quality: GlassQuality): String = stringResource(
    when (quality) {
        GlassQuality.Full -> R.string.quality_full
        GlassQuality.NoRefraction -> R.string.quality_no_refraction
        GlassQuality.Static -> R.string.quality_static
    },
)

/** Live rendering figures. A plain dark pill on purpose: the instrument must not cost glass. */
@Composable
internal fun FrameMeter(report: FrameReport, modifier: Modifier = Modifier) {
    val tier = qualityName(report.quality)
    val text = if (report.fps >= ACTIVE_FPS_THRESHOLD) {
        stringResource(
            R.string.meter_active,
            report.fps,
            String.format(Locale.getDefault(), "%.1f", report.p95Millis),
            (report.jankRatio * 100f).roundToInt(),
            tier,
        )
    } else {
        stringResource(R.string.meter_idle, report.refreshRate, tier)
    }
    BasicText(
        text = text,
        style = LucentType.meter.copy(color = Color.White),
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.5f), CircleShape)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    )
}

@Composable
internal fun SettingsButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val glass = LocalGlass.current
    val description = stringResource(R.string.glass_settings)
    Box(
        modifier
            .semantics { contentDescription = description }
            .pressable(onClick = onClick)
            .size(44.dp)
            .glass(shape = { ButtonShape }, role = GlassRole.Thin)
            .drawBehind {
                val glyph = if (glass.prefersLightContent(GlassRole.Thin)) Color.White else GlyphDark
                // "Sliders" glyph: three tracks, each with a knob at a different position.
                val left = size.width * 0.3f
                val right = size.width * 0.7f
                KnobPositions.forEachIndexed { index, knob ->
                    val y = size.height * (0.34f + 0.16f * index)
                    drawLine(
                        color = glyph,
                        start = Offset(left, y),
                        end = Offset(right, y),
                        strokeWidth = 1.8.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    drawCircle(
                        color = glyph,
                        radius = 2.6.dp.toPx(),
                        center = Offset(lerp(left, right, knob), y),
                    )
                }
            },
    )
}

private val KnobPositions = floatArrayOf(0.68f, 0.32f, 0.56f)
private val GlyphDark = Color(0xFF101014)

@Composable
internal fun ControlPanel(
    progress: SpringValue,
    settings: LucentSettings,
    activeQuality: GlassQuality,
    stress: Boolean,
    isDefaultHome: Boolean,
    onSettings: ((LucentSettings) -> LucentSettings) -> Unit,
    onStress: (Boolean) -> Unit,
    onPickPhoto: () -> Unit,
    onRequestDefaultHome: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalLucentColors.current
    val body = LucentType.body.copy(color = colors.onGlass)
    val caption = LucentType.caption.copy(color = colors.onGlassMuted)

    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onDismiss() } }) {
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(start = 12.dp, end = 12.dp, top = 58.dp)
                .fillMaxWidth()
                .glass(
                    shape = { PanelShape },
                    role = GlassRole.Thick,
                    // Grows out of the settings button in the top-right corner.
                    layerBlock = {
                        val p = progress.value
                        val scale = lerp(0.6f, 1f, p)
                        transformOrigin = TransformOrigin(0.93f, 0f)
                        scaleX = scale
                        scaleY = scale
                        alpha = p.coerceIn(0f, 1f)
                    },
                )
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(horizontal = 18.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            BasicText(stringResource(R.string.glass_title), style = LucentType.title.copy(color = colors.onGlass))

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                BasicText(stringResource(R.string.glass_transparency), style = body)
                LucentSlider(
                    value = settings.glass.transparency,
                    onValueChange = { value -> onSettings { it.copy(glass = it.glass.copy(transparency = value)) } },
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    BasicText(stringResource(R.string.glass_clear), style = caption)
                    BasicText(stringResource(R.string.glass_tinted), style = caption)
                }
            }

            SwitchRow(
                label = stringResource(R.string.glass_reduce_transparency),
                checked = settings.glass.reduceTransparency,
                onCheckedChange = { value ->
                    onSettings { it.copy(glass = it.glass.copy(reduceTransparency = value)) }
                },
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BasicText(stringResource(R.string.quality_title), style = body)
                LucentSegmented(
                    options = listOf(
                        stringResource(R.string.quality_auto),
                        stringResource(R.string.quality_full),
                        stringResource(R.string.quality_no_refraction),
                        stringResource(R.string.quality_static),
                    ),
                    selectedIndex = settings.glass.qualityMode.ordinal,
                    onSelect = { index ->
                        onSettings { it.copy(glass = it.glass.copy(qualityMode = QualityMode.entries[index])) }
                    },
                )
                val description = stringResource(
                    when (activeQuality) {
                        GlassQuality.Full -> R.string.quality_full_description
                        GlassQuality.NoRefraction -> R.string.quality_no_refraction_description
                        GlassQuality.Static -> R.string.quality_static_description
                    },
                )
                BasicText(
                    text = stringResource(R.string.quality_active, "${qualityName(activeQuality)} · $description"),
                    style = caption,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BasicText(stringResource(R.string.wallpaper_title), style = body)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ShaderWallpaper.entries.forEach { shader ->
                        ShaderSwatch(
                            shader = shader,
                            selected = (settings.wallpaper as? Wallpaper.Procedural)?.shader == shader,
                            onClick = { onSettings { it.copy(wallpaper = Wallpaper.Procedural(shader)) } },
                        )
                    }
                    PhotoSwatch(selected = settings.wallpaper is Wallpaper.Image, onClick = onPickPhoto)
                }
            }

            SwitchRow(label = stringResource(R.string.stress_test), checked = stress, onCheckedChange = onStress)
            SwitchRow(
                label = stringResource(R.string.show_frame_meter),
                checked = settings.showFrameMeter,
                onCheckedChange = { value -> onSettings { it.copy(showFrameMeter = value) } },
            )

            if (isDefaultHome) {
                BasicText(stringResource(R.string.default_home_active), style = caption)
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    BasicText(stringResource(R.string.default_home_row), style = body, modifier = Modifier.weight(1f))
                    Spacer(Modifier.size(12.dp))
                    LucentButton(
                        text = stringResource(R.string.default_home_action),
                        primary = true,
                        onClick = onRequestDefaultHome,
                    )
                }
            }
        }
    }
}

/** A capsule button: filled with the accent colour when [primary], quiet otherwise. */
@Composable
internal fun LucentButton(text: String, primary: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalLucentColors.current
    BasicText(
        text = text,
        style = LucentType.bodyStrong.copy(
            color = if (primary) Color.White else colors.onGlass,
            textAlign = TextAlign.Center,
        ),
        maxLines = 1,
        modifier = modifier
            .pressable(pressedScale = 0.95f, onClick = onClick)
            .background(if (primary) colors.accent else colors.controlTrack, CircleShape)
            .padding(horizontal = 18.dp, vertical = 10.dp),
    )
}

/**
 * Asks, once, to become the device's home screen: without it Lucent is only an app that Home
 * leads away from.
 */
@Composable
internal fun DefaultHomePrompt(progress: SpringValue, onAccept: () -> Unit, onLater: () -> Unit) {
    val colors = LocalLucentColors.current
    Box(
        Modifier
            .fillMaxSize()
            // The choice is deliberate: a tap beside the card does nothing.
            .pointerInput(Unit) { detectTapGestures { } }
            .drawBehind { drawRect(Color.Black.copy(alpha = 0.32f * progress.value.coerceIn(0f, 1f))) },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 28.dp)
                .fillMaxWidth()
                .glass(
                    shape = { PanelShape },
                    role = GlassRole.Thick,
                    layerBlock = {
                        val p = progress.value
                        val scale = lerp(0.9f, 1f, p)
                        scaleX = scale
                        scaleY = scale
                        alpha = p.coerceIn(0f, 1f)
                    },
                )
                .padding(horizontal = 22.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BasicText(
                stringResource(R.string.default_home_title),
                style = LucentType.title.copy(color = colors.onGlass),
            )
            BasicText(stringResource(R.string.default_home_body), style = LucentType.body.copy(color = colors.onGlass))
            Spacer(Modifier.size(2.dp))
            LucentButton(
                text = stringResource(R.string.default_home_action),
                primary = true,
                onClick = onAccept,
                modifier = Modifier.fillMaxWidth(),
            )
            LucentButton(
                text = stringResource(R.string.default_home_later),
                primary = false,
                onClick = onLater,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val colors = LocalLucentColors.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        BasicText(label, style = LucentType.body.copy(color = colors.onGlass), modifier = Modifier.weight(1f))
        Spacer(Modifier.size(12.dp))
        LucentSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/** A live miniature of a procedural wallpaper. */
@Composable
private fun ShaderSwatch(shader: ShaderWallpaper, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalLucentColors.current
    val runtimeShader = remember(shader) { RuntimeShader(shader.source) }
    val brush = remember(runtimeShader) { ShaderBrush(runtimeShader) }
    val shape = remember { IconShape.shape(SwatchSize) }
    val name = stringResource(shader.nameRes)
    Box(
        Modifier
            .semantics { contentDescription = name }
            .pressable(onClick = onClick)
            .size(SwatchSize)
            .drawWithCache {
                val outline = shape.createOutline(size, layoutDirection, this)
                val ring = Stroke(width = 2.5.dp.toPx())
                onDrawBehind {
                    runtimeShader.setFloatUniform("iResolution", size.width, size.height)
                    runtimeShader.setFloatUniform("iTime", 0f)
                    drawOutline(outline, brush)
                    if (selected) drawOutline(outline, colors.accent, style = ring)
                }
            },
    )
}

/** Opens the system photo picker; the chosen image becomes the wallpaper. */
@Composable
private fun PhotoSwatch(selected: Boolean, onClick: () -> Unit) {
    val colors = LocalLucentColors.current
    val shape = remember { IconShape.shape(SwatchSize) }
    val description = stringResource(R.string.wallpaper_photo)
    Box(
        Modifier
            .semantics { contentDescription = description }
            .pressable(onClick = onClick)
            .size(SwatchSize)
            .drawWithCache {
                val outline = shape.createOutline(size, layoutDirection, this)
                val ring = Stroke(width = 2.5.dp.toPx())
                val arm = size.minDimension * 0.17f
                onDrawBehind {
                    drawOutline(outline, colors.controlTrack)
                    drawLine(
                        color = colors.onGlass,
                        start = Offset(center.x - arm, center.y),
                        end = Offset(center.x + arm, center.y),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = colors.onGlass,
                        start = Offset(center.x, center.y - arm),
                        end = Offset(center.x, center.y + arm),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    if (selected) drawOutline(outline, colors.accent, style = ring)
                }
            },
    )
}
