package app.lucent.launcher.home

import android.graphics.RuntimeShader
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import app.lucent.launcher.R
import app.lucent.launcher.data.GridSettings
import app.lucent.launcher.data.IconScale
import app.lucent.launcher.data.LucentSettings
import app.lucent.launcher.glass.FrameReport
import app.lucent.launcher.glass.GlassQuality
import app.lucent.launcher.glass.GlassRole
import app.lucent.launcher.glass.LocalGlass
import app.lucent.launcher.glass.QualityMode
import app.lucent.launcher.glass.glass
import app.lucent.launcher.icons.IconMode
import app.lucent.launcher.icons.IconPackInfo
import app.lucent.launcher.icons.IconShape
import app.lucent.launcher.icons.IconStyle
import app.lucent.launcher.icons.IconTone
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
    val locale = LocalConfiguration.current.locales[0]
    val text = if (report.fps >= ACTIVE_FPS_THRESHOLD) {
        stringResource(
            R.string.meter_active,
            report.fps,
            String.format(locale, "%.1f", report.p95Millis),
            (report.jankRatio * 100f).roundToInt(),
            tier,
        )
    } else {
        stringResource(R.string.meter_idle, report.refreshRate, tier)
    }
    // How long coming home took, once it has happened: the figure to judge "instant" by.
    val back = if (report.returnMillis > 0f) {
        stringResource(R.string.meter_return, report.returnMillis.roundToInt())
    } else {
        ""
    }
    BasicText(
        text = text + back,
        style = LucentType.meter.copy(color = Color.White),
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.5f), CircleShape)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    )
}

@Composable
internal fun ControlPanel(
    progress: SpringValue,
    settings: LucentSettings,
    activeQuality: GlassQuality,
    stress: Boolean,
    isDefaultHome: Boolean,
    badgeAccess: Boolean,
    tiltAvailable: Boolean,
    iconPacks: List<IconPackInfo>,
    onChooseWeatherPlace: () -> Unit,
    onChooseConcealedApps: () -> Unit,
    onTakeOver: () -> Unit,
    onRunSetup: () -> Unit,
    onOpenBadgeAccess: () -> Unit,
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
                .navigationBarsPadding()
                .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 10.dp)
                .fillMaxWidth()
                .glass(
                    shape = { PanelShape },
                    role = GlassRole.Thick,
                    // Comes down from the top edge.
                    layerBlock = {
                        val p = progress.value
                        val scale = lerp(0.86f, 1f, p)
                        transformOrigin = TransformOrigin(0.5f, 0f)
                        scaleX = scale
                        scaleY = scale
                        alpha = p.coerceIn(0f, 1f)
                    },
                )
                .pointerInput(Unit) { detectTapGestures { } }
                // On a short screen the settings scroll inside the panel.
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            BasicText(stringResource(R.string.glass_title), style = LucentType.title.copy(color = colors.onGlass))

            Column(Modifier.fillMaxWidth().panelGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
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

            Column(Modifier.fillMaxWidth().panelGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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

            Column(Modifier.fillMaxWidth().panelGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BasicText(stringResource(R.string.wallpaper_title), style = body)
                // Wraps: there are more wallpapers than fit on one line.
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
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

            Column(Modifier.fillMaxWidth().panelGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BasicText(stringResource(R.string.grid_title), style = body)
                LucentSegmented(
                    options = (GridSettings.MIN_COLUMNS..GridSettings.MAX_COLUMNS).map {
                        stringResource(R.string.grid_columns, it)
                    },
                    selectedIndex = settings.grid.columns - GridSettings.MIN_COLUMNS,
                    onSelect = { index ->
                        onSettings { it.copy(grid = it.grid.copy(columns = GridSettings.MIN_COLUMNS + index)) }
                    },
                )
                LucentSegmented(
                    options = listOf(
                        stringResource(R.string.grid_icons_small),
                        stringResource(R.string.grid_icons_medium),
                        stringResource(R.string.grid_icons_large),
                    ),
                    selectedIndex = settings.grid.iconSize.ordinal,
                    onSelect = { index ->
                        onSettings { it.copy(grid = it.grid.copy(iconSize = IconScale.entries[index])) }
                    },
                )
                SwitchRow(
                    label = stringResource(R.string.grid_labels),
                    checked = settings.grid.showLabels,
                    onCheckedChange = { value -> onSettings { it.copy(grid = it.grid.copy(showLabels = value)) } },
                )
            }

            Column(Modifier.fillMaxWidth().panelGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BasicText(stringResource(R.string.icons_title), style = body)
                LucentSegmented(
                    options = listOf(
                        stringResource(R.string.icons_light),
                        stringResource(R.string.icons_dark),
                        stringResource(R.string.icons_tinted),
                    ),
                    selectedIndex = settings.icons.mode.ordinal,
                    onSelect = { index ->
                        onSettings { it.copy(icons = it.icons.copy(mode = IconMode.entries[index])) }
                    },
                )
                if (settings.icons.mode == IconMode.Tinted) {
                    LucentSlider(
                        value = settings.icons.tintHue / HUE_SPAN,
                        onValueChange = { value ->
                            onSettings { it.copy(icons = it.icons.copy(tintHue = IconStyle.snapHue(value * HUE_SPAN))) }
                        },
                    )
                    HueStrip()
                }
                BasicText(stringResource(R.string.icons_pack), style = caption)
                if (iconPacks.isEmpty()) {
                    // Said plainly instead of showing a list with nothing to choose.
                    BasicText(stringResource(R.string.icons_pack_none_installed), style = caption)
                } else {
                    ChoiceRow(
                        label = stringResource(R.string.icons_pack_none),
                        selected = settings.icons.pack == null,
                        onClick = { onSettings { it.copy(icons = it.icons.copy(pack = null)) } },
                    )
                    iconPacks.forEach { pack ->
                        ChoiceRow(
                            label = pack.label,
                            selected = settings.icons.pack == pack.packageName,
                            onClick = { onSettings { it.copy(icons = it.icons.copy(pack = pack.packageName)) } },
                        )
                    }
                }
            }

            Column(Modifier.fillMaxWidth().panelGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                BasicText(stringResource(R.string.weather_title), style = body)
                BasicText(
                    settings.weatherPlace?.let { place ->
                        if (place.region.isEmpty()) place.name else "${place.name}, ${place.region}"
                    } ?: stringResource(R.string.weather_place_unset),
                    style = caption,
                )
                LucentButton(
                    stringResource(R.string.weather_place_change),
                    primary = false,
                    onClick = onChooseWeatherPlace,
                )
            }

            Column(Modifier.fillMaxWidth().panelGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                BasicText(stringResource(R.string.concealed_title), style = body)
                val count = settings.concealedApps.size
                BasicText(
                    if (count == 0) {
                        stringResource(R.string.concealed_none)
                    } else {
                        pluralStringResource(R.plurals.concealed_count, count, count)
                    },
                    style = caption,
                )
                LucentButton(
                    stringResource(R.string.concealed_choose),
                    primary = false,
                    onClick = onChooseConcealedApps,
                )
            }

            Column(Modifier.fillMaxWidth().panelGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                BasicText(stringResource(R.string.takeover_section), style = body)
                BasicText(stringResource(R.string.takeover_caption), style = caption)
                LucentButton(stringResource(R.string.takeover_action), primary = false, onClick = onTakeOver)
            }

            Column(Modifier.fillMaxWidth().panelGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                BasicText(stringResource(R.string.motion_title), style = body)
                SwitchRow(
                    label = stringResource(R.string.motion_parallax),
                    checked = settings.motion.parallax,
                    onCheckedChange = { value -> onSettings { it.copy(motion = it.motion.copy(parallax = value)) } },
                )
                // Offered only where the phone can tell how it is held.
                if (tiltAvailable) {
                    SwitchRow(
                        label = stringResource(R.string.motion_tilt_reflections),
                        checked = settings.motion.tiltReflections,
                        onCheckedChange = { value ->
                            onSettings { it.copy(motion = it.motion.copy(tiltReflections = value)) }
                        },
                    )
                }
            }

            Column(Modifier.fillMaxWidth().panelGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SwitchRow(
                    label = stringResource(R.string.badges_title),
                    checked = settings.showBadges,
                    onCheckedChange = { value ->
                        onSettings { it.copy(showBadges = value) }
                        // Turned on without the access it needs: straight to where it is given.
                        if (value && !badgeAccess) onOpenBadgeAccess()
                    },
                )
                BasicText(stringResource(R.string.badges_caption), style = caption)
                if (settings.showBadges && !badgeAccess) {
                    BasicText(stringResource(R.string.badges_need_access), style = caption)
                    LucentButton(
                        text = stringResource(R.string.badges_open_access),
                        primary = false,
                        onClick = onOpenBadgeAccess,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            SwitchRow(label = stringResource(R.string.stress_test), checked = stress, onCheckedChange = onStress)
            SwitchRow(
                label = stringResource(R.string.show_frame_meter),
                checked = settings.showFrameMeter,
                onCheckedChange = { value -> onSettings { it.copy(showFrameMeter = value) } },
            )

            LucentButton(
                text = stringResource(R.string.onboarding_again),
                primary = false,
                onClick = onRunSetup,
                modifier = Modifier.fillMaxWidth(),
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

/**
 * Sets a section of the panel on a card of its own, so that the panel reads as a few groups
 * rather than as one long list. The card is painted past the section's bounds, in the space
 * between sections: nothing moves.
 */
@Composable
private fun Modifier.panelGroup(): Modifier {
    val fill = LocalLucentColors.current.onGlass.copy(alpha = GROUP_FILL)
    return drawBehind {
        val sideways = GroupOutsetSideways.toPx()
        val upwards = GroupOutsetUpwards.toPx()
        drawRoundRect(
            color = fill,
            topLeft = Offset(-sideways, -upwards),
            size = Size(size.width + sideways * 2f, size.height + upwards * 2f),
            cornerRadius = CornerRadius(GroupCorner.toPx()),
        )
    }
}

private const val GROUP_FILL = 0.07f
private val GroupOutsetSideways = 10.dp
private val GroupOutsetUpwards = 5.dp
private val GroupCorner = 16.dp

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

/** One of several things of which exactly one is chosen. */
@Composable
private fun ChoiceRow(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalLucentColors.current
    Row(
        Modifier.fillMaxWidth().pressable(pressedScale = 0.98f, onClick = onClick).padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(label, style = LucentType.body.copy(color = colors.onGlass), modifier = Modifier.weight(1f))
        Spacer(Modifier.size(12.dp))
        Box(
            Modifier.size(20.dp).drawBehind {
                drawCircle(colors.onGlassMuted, style = Stroke(1.5.dp.toPx()))
                if (selected) drawCircle(colors.accent, radius = size.minDimension / 2f - 4.dp.toPx())
            },
        )
    }
}

/** The colours the tint slider above it runs through. */
@Composable
private fun HueStrip() {
    val brush = remember {
        Brush.horizontalGradient((0..HUE_STOPS).map { Color(IconTone.hsv(it * HUE_SPAN / HUE_STOPS, 0.7f, 0.95f)) })
    }
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).size(6.dp).background(brush, CircleShape))
}

private const val HUE_SPAN = 360f
private const val HUE_STOPS = 12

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
internal fun ShaderSwatch(shader: ShaderWallpaper, selected: Boolean, onClick: () -> Unit) {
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
