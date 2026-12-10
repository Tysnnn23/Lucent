package app.lucent.launcher.home

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.util.lerp
import app.lucent.launcher.R
import app.lucent.launcher.glass.GlassRole
import app.lucent.launcher.glass.glass
import app.lucent.launcher.motion.SpringValue
import app.lucent.launcher.motion.pressable
import app.lucent.launcher.ui.LocalLucentColors
import app.lucent.launcher.ui.LucentType
import app.lucent.launcher.weather.DayForecast
import app.lucent.launcher.weather.PositionStatus
import app.lucent.launcher.weather.Sky
import app.lucent.launcher.weather.WeatherPlace
import app.lucent.launcher.weather.WeatherReport
import com.kyant.shapes.RoundedRectangle
import java.time.format.TextStyle as DateTextStyle
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay

/**
 * What the weather widget has to show.
 *
 * @param place the town chosen, or null when none has been yet.
 * @param report the last weather fetched for it, possibly old; null when there is none.
 * @param failed the last attempt to fetch did not get through.
 */
data class WeatherState(
    val place: WeatherPlace? = null,
    val report: WeatherReport? = null,
    val failed: Boolean = false,
)

internal val LocalWeather = staticCompositionLocalOf { WeatherState() }

@Composable
internal fun skyName(sky: Sky): String = stringResource(
    when (sky) {
        Sky.Clear -> R.string.weather_clear
        Sky.PartlyCloudy -> R.string.weather_partly_cloudy
        Sky.Cloudy -> R.string.weather_cloudy
        Sky.Fog -> R.string.weather_fog
        Sky.Drizzle -> R.string.weather_drizzle
        Sky.Rain -> R.string.weather_rain
        Sky.Showers -> R.string.weather_showers
        Sky.Snow -> R.string.weather_snow
        Sky.Storm -> R.string.weather_storm
    },
)

/** The weather at the chosen town; before one is chosen, an invitation to choose. */
@Composable
internal fun WeatherWidget(size: WidgetSize, ink: Color) {
    val state = LocalWeather.current
    val place = state.place
    val report = state.report
    val muted = ink.copy(alpha = 0.78f)
    val locale = LocalConfiguration.current.locales[0]
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp)) {
        val glyph = min(maxHeight * 0.4f, 46.dp)
        if (place == null) {
            Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                SkyGlyph(
                    Sky.PartlyCloudy,
                    isDay = true,
                    ink = ink,
                    modifier = Modifier.size(glyph),
                )
                Spacer(Modifier.height(8.dp))
                BasicText(
                    stringResource(R.string.weather_choose_place),
                    style = LucentType.caption.copy(color = muted, textAlign = TextAlign.Center),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            return@BoxWithConstraints
        }
        val figure = min(maxHeight * 0.36f, 50.dp)
        val status = when {
            // Old weather is still shown, and said to be old.
            state.failed -> stringResource(R.string.weather_offline)

            report == null -> stringResource(R.string.weather_loading)

            else -> skyName(report.sky)
        }
        val today = report?.days?.firstOrNull()
        val now: @Composable (Modifier) -> Unit = { modifier ->
            Column(modifier) {
                BasicText(
                    place.name,
                    style = LucentType.bodyStrong.copy(color = ink),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // No report, no number: a dash rather than a guess.
                BasicText(report?.let { "${it.temperature}°" } ?: "–", style = figures(figure, ink = ink), maxLines = 1)
                Spacer(Modifier.weight(1f))
                if (report != null) SkyGlyph(report.sky, report.isDay, ink, Modifier.size(24.dp))
                BasicText(
                    status,
                    style = LucentType.caption.copy(color = muted),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (today != null) {
                    BasicText(
                        stringResource(R.string.weather_high_low, today.high, today.low),
                        style = LucentType.caption.copy(color = muted),
                        maxLines = 1,
                    )
                }
            }
        }
        val days = report?.days.orEmpty()
        when (size) {
            WidgetSize.Small -> now(Modifier.fillMaxSize())

            WidgetSize.Medium -> Row(Modifier.fillMaxSize()) {
                now(Modifier.weight(0.8f).fillMaxSize())
                Spacer(Modifier.width(10.dp))
                Row(Modifier.weight(1.5f).fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    days.forEach { day ->
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            BasicText(
                                weekday(day, locale),
                                style = LucentType.caption.copy(color = muted),
                                maxLines = 1,
                            )
                            Spacer(Modifier.height(6.dp))
                            SkyGlyph(day.sky, isDay = true, ink = ink, modifier = Modifier.size(24.dp))
                            Spacer(Modifier.height(6.dp))
                            BasicText("${day.high}°", style = LucentType.bodyStrong.copy(color = ink), maxLines = 1)
                            BasicText("${day.low}°", style = LucentType.caption.copy(color = muted), maxLines = 1)
                        }
                    }
                }
            }

            WidgetSize.Large, WidgetSize.ExtraLarge -> Column(Modifier.fillMaxSize()) {
                now(Modifier.fillMaxWidth().weight(1f))
                Spacer(Modifier.height(10.dp))
                Column(Modifier.fillMaxWidth().weight(1.3f), verticalArrangement = Arrangement.SpaceEvenly) {
                    days.forEach { day ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            BasicText(
                                weekday(day, locale, DateTextStyle.FULL),
                                style = LucentType.body.copy(color = ink),
                                maxLines = 1,
                                modifier = Modifier.weight(1f),
                            )
                            SkyGlyph(day.sky, isDay = true, ink = ink, modifier = Modifier.size(24.dp))
                            BasicText(
                                "${day.low}°",
                                style = LucentType.body.copy(color = muted, textAlign = TextAlign.End),
                                maxLines = 1,
                                modifier = Modifier.width(52.dp),
                            )
                            BasicText(
                                "${day.high}°",
                                style = LucentType.bodyStrong.copy(color = ink, textAlign = TextAlign.End),
                                maxLines = 1,
                                modifier = Modifier.width(48.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun weekday(day: DayForecast, locale: java.util.Locale, length: DateTextStyle = DateTextStyle.SHORT): String =
    day.date.dayOfWeek.getDisplayName(length, locale).replaceFirstChar { it.titlecase(locale) }

/** A small drawing of [sky]; by night a clear sky shows the moon. */
@Composable
internal fun SkyGlyph(sky: Sky, isDay: Boolean, ink: Color, modifier: Modifier = Modifier) {
    val name = skyName(sky)
    Box(modifier.semantics { contentDescription = name }.drawBehind { drawSky(sky, isDay, ink) })
}

private val SunColor = Color(0xFFFFCB45)
private val MoonColor = Color(0xFFE9E4CE)
private val RainColor = Color(0xFF7FC6FF)

private fun DrawScope.drawSky(sky: Sky, isDay: Boolean, ink: Color) {
    // A cloud drawn in translucent ink would show where its parts overlap.
    val cloud = ink.copy(alpha = 1f)
    when (sky) {
        Sky.Clear -> light(isDay, Offset(0.5f, 0.5f), 0.24f)

        Sky.PartlyCloudy -> {
            light(isDay, Offset(0.36f, 0.36f), 0.17f)
            cloud(cloud, Offset(0.1f, 0.14f), 0.86f)
        }

        Sky.Cloudy -> cloud(cloud, Offset(0f, 0f), 1f)

        Sky.Fog -> {
            cloud(cloud, Offset(0f, -0.12f), 1f)
            listOf(0.74f, 0.88f).forEach { y -> stroke(cloud, Offset(0.24f, y), Offset(0.78f, y)) }
        }

        Sky.Drizzle -> {
            cloud(cloud, Offset(0f, -0.12f), 1f)
            listOf(0.34f, 0.52f, 0.7f).forEach { x -> stroke(RainColor, Offset(x, 0.76f), Offset(x - 0.02f, 0.82f)) }
        }

        Sky.Rain -> {
            cloud(cloud, Offset(0f, -0.12f), 1f)
            listOf(0.36f, 0.54f, 0.72f).forEach { x -> stroke(RainColor, Offset(x, 0.74f), Offset(x - 0.07f, 0.92f)) }
        }

        Sky.Showers -> {
            light(isDay, Offset(0.34f, 0.3f), 0.15f)
            cloud(cloud, Offset(0.1f, 0.02f), 0.86f)
            listOf(0.46f, 0.68f).forEach { x -> stroke(RainColor, Offset(x, 0.76f), Offset(x - 0.07f, 0.93f)) }
        }

        Sky.Snow -> {
            cloud(cloud, Offset(0f, -0.12f), 1f)
            listOf(0.34f, 0.52f, 0.7f).forEachIndexed { index, x ->
                drawCircle(cloud, 0.04f * size.minDimension, at(Offset(x, if (index == 1) 0.9f else 0.8f)))
            }
        }

        Sky.Storm -> {
            cloud(cloud, Offset(0f, -0.12f), 1f)
            val bolt = Path().apply {
                listOf(0.56f to 0.66f, 0.4f to 0.84f, 0.5f to 0.84f, 0.44f to 0.99f, 0.64f to 0.78f, 0.54f to 0.78f)
                    .forEachIndexed { index, (x, y) ->
                        val point = at(Offset(x, y))
                        if (index == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y)
                    }
                close()
            }
            drawPath(bolt, SunColor)
        }
    }
}

/** A point of the unit square, on the drawing. */
private fun DrawScope.at(unit: Offset) = Offset(unit.x * size.width, unit.y * size.height)

private fun DrawScope.stroke(color: Color, from: Offset, to: Offset) =
    drawLine(color, at(from), at(to), strokeWidth = 0.07f * size.minDimension, cap = StrokeCap.Round)

/** The sun with its rays, or by night a crescent moon. */
private fun DrawScope.light(isDay: Boolean, center: Offset, radius: Float) {
    val middle = at(center)
    val r = radius * size.minDimension
    if (isDay) {
        drawCircle(SunColor, r, middle)
        repeat(SUN_RAYS) { ray ->
            val angle = ray * (2 * Math.PI / SUN_RAYS)
            val direction = Offset(cos(angle).toFloat(), sin(angle).toFloat())
            drawLine(
                SunColor,
                middle + direction * (r * 1.4f),
                middle + direction * (r * 1.85f),
                strokeWidth = r * 0.3f,
                cap = StrokeCap.Round,
            )
        }
    } else {
        val moon = Path().apply { addOval(androidx.compose.ui.geometry.Rect(middle, r * 1.25f)) }
        val bite = Path().apply {
            addOval(androidx.compose.ui.geometry.Rect(middle + Offset(r * 0.62f, -r * 0.45f), r * 1.05f))
        }
        drawPath(Path.combine(androidx.compose.ui.graphics.PathOperation.Difference, moon, bite), MoonColor)
    }
}

/** A cloud filling the middle of the drawing, moved by [shift] and shrunk to [scale]. */
private fun DrawScope.cloud(color: Color, shift: Offset, scale: Float) {
    fun point(x: Float, y: Float) = at(Offset(shift.x + x * scale, shift.y + y * scale))
    val unit = size.minDimension * scale
    drawCircle(color, 0.16f * unit, point(0.34f, 0.56f))
    drawCircle(color, 0.21f * unit, point(0.54f, 0.46f))
    drawCircle(color, 0.14f * unit, point(0.72f, 0.58f))
    val corner = point(0.18f, 0.5f)
    drawRoundRect(
        color = color,
        topLeft = corner,
        size = Size(0.68f * unit, 0.22f * unit),
        cornerRadius = CornerRadius(0.11f * unit),
    )
}

private const val SUN_RAYS = 8

/**
 * Where a town is chosen for the weather: its name is typed, the places found are listed, a
 * tap takes one. The name typed is sent to the geocoding service as it is searched for, which
 * the sheet says in so many words.
 *
 * @param search the places called a name, or null when the search could not be made.
 */
@Composable
internal fun WeatherPlaceSheet(
    progress: SpringValue,
    active: Boolean,
    current: WeatherPlace?,
    position: PositionStatus,
    search: suspend (String) -> List<WeatherPlace>?,
    onUsePosition: () -> Unit,
    onPick: (WeatherPlace) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalLucentColors.current
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<List<WeatherPlace>?>(emptyList()) }
    var asked by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(active) {
        if (active) {
            focus.requestFocus()
        } else {
            focusManager.clearFocus()
            keyboard?.hide()
        }
    }
    // Asked once typing pauses, not on every letter.
    LaunchedEffect(query) {
        val name = query.trim()
        if (name.length < MIN_QUERY) {
            searching = false
            found = emptyList()
            asked = ""
            return@LaunchedEffect
        }
        searching = true
        delay(SEARCH_PAUSE_MILLIS)
        found = search(name)
        asked = name
        searching = false
    }

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { onDismiss() } }
            .drawBehind { drawRect(Color.Black.copy(alpha = 0.22f * progress.value.coerceIn(0f, 1f))) },
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .glass(
                        shape = { SheetShape },
                        role = GlassRole.Thick,
                        layerBlock = {
                            val p = progress.value
                            alpha = p.coerceIn(0f, 1f)
                            translationY = lerp(-24.dp.toPx(), 0f, p)
                        },
                    )
                    .pointerInput(Unit) { detectTapGestures { } }
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BasicText(
                    stringResource(R.string.weather_place_title),
                    style = LucentType.title.copy(color = colors.onGlass),
                )
                val body = LucentType.body.copy(color = colors.onGlass)
                val caption = LucentType.caption.copy(color = colors.onGlassMuted)
                val places = found
                when {
                    searching -> BasicText(stringResource(R.string.weather_searching), style = caption)

                    places == null -> BasicText(stringResource(R.string.weather_search_failed), style = body)

                    places.isEmpty() && asked.isNotEmpty() ->
                        BasicText(stringResource(R.string.weather_place_none, asked), style = body)

                    places.isEmpty() -> {
                        if (current != null) {
                            BasicText(stringResource(R.string.weather_place_current, current.name), style = body)
                        }
                        BasicText(stringResource(R.string.weather_place_hint), style = caption)
                        // The other way to say where: let the weather follow the phone.
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .pressable(pressedScale = 0.98f, enabled = position != PositionStatus.Locating) {
                                    onUsePosition()
                                }
                                .padding(vertical = 5.dp),
                        ) {
                            BasicText(
                                stringResource(R.string.weather_use_position),
                                style = LucentType.bodyStrong.copy(color = colors.accent),
                                maxLines = 1,
                            )
                            BasicText(
                                stringResource(
                                    when (position) {
                                        PositionStatus.Off -> R.string.weather_position_off
                                        PositionStatus.Locating -> R.string.weather_position_locating
                                        PositionStatus.Following -> R.string.weather_position_following
                                        PositionStatus.Failed -> R.string.weather_position_failed
                                    },
                                ),
                                style = caption,
                            )
                        }
                    }

                    else -> places.forEach { place ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .pressable(pressedScale = 0.98f) { onPick(place) }
                                .padding(vertical = 5.dp),
                        ) {
                            BasicText(
                                place.name,
                                style = LucentType.bodyStrong.copy(color = colors.onGlass),
                                maxLines = 1,
                            )
                            if (place.region.isNotEmpty()) BasicText(place.region, style = caption, maxLines = 1)
                        }
                    }
                }
                // Said where it happens: this is the one thing Lucent sends anywhere.
                BasicText(stringResource(R.string.weather_privacy), style = caption)
            }

            Spacer(Modifier.weight(1f))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .glass(
                        shape = { FieldShape },
                        role = GlassRole.Thick,
                        layerBlock = {
                            val p = progress.value
                            alpha = p.coerceIn(0f, 1f)
                            translationY = lerp(24.dp.toPx(), 0f, p)
                        },
                    )
                    .pointerInput(Unit) { detectTapGestures { focus.requestFocus() } }
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MagnifierGlyph(color = colors.onGlassMuted, modifier = Modifier.size(17.dp))
                Spacer(Modifier.size(10.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        BasicText(
                            stringResource(R.string.weather_place_field),
                            style = LucentType.body.copy(color = colors.onGlassMuted),
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it.replace("\n", "").take(MAX_QUERY) },
                        singleLine = true,
                        textStyle = LucentType.body.copy(color = colors.onGlass, textAlign = TextAlign.Start),
                        cursorBrush = SolidColor(colors.accent),
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Words,
                            imeAction = ImeAction.Search,
                        ),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    )
                }
            }
        }
    }
}

private val SheetShape = RoundedRectangle(30.dp)
private val FieldShape = RoundedRectangle(26.dp)
private const val MIN_QUERY = 2
private const val MAX_QUERY = 60
private const val SEARCH_PAUSE_MILLIS = 450L
