package app.lucent.launcher.home

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.lucent.launcher.R
import app.lucent.launcher.calendar.Agenda
import app.lucent.launcher.calendar.AgendaDay
import app.lucent.launcher.calendar.AgendaState
import app.lucent.launcher.calendar.CalendarEvent
import app.lucent.launcher.glass.GlassRole
import app.lucent.launcher.glass.GlassSource
import app.lucent.launcher.glass.LocalGlass
import app.lucent.launcher.glass.glass
import app.lucent.launcher.motion.LucentSprings
import app.lucent.launcher.motion.SpringValue
import app.lucent.launcher.motion.pressable
import app.lucent.launcher.motion.rememberHaptics
import app.lucent.launcher.motion.rememberSpringValue
import app.lucent.launcher.ui.Inter
import app.lucent.launcher.ui.LocalLucentColors
import app.lucent.launcher.ui.LucentType
import app.lucent.launcher.widgets.WidgetProvider
import com.kyant.shapes.RoundedRectangle
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle as DateTextStyle
import java.time.temporal.WeekFields
import java.util.Locale
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val WidgetShape = RoundedRectangle(30.dp)

/** Room left around each widget's pane. */
internal val WidgetGap = 7.dp

/** How far from a pane's corner its marks (remove, stack, resize) keep touches to themselves. */
internal val WidgetMarkReach = 34.dp
private val NARROW_PANE = 120.dp

/** A warm mark that reads on glass over any wallpaper, where the theme's blue is lost on blue. */
private val WidgetAccent = Color(0xFFFF6B5E)
private val HandleSize = 30.dp
private val RemoveSize = 24.dp
private val InkDark = Color(0xFF16161A)

/** How much of the page's width a dragged corner must leave behind to mean "half width". */
private const val HALF_WIDTH_BELOW = 0.75f

@Composable
internal fun widgetName(kind: WidgetKind): String = stringResource(
    when (kind) {
        WidgetKind.Clock -> R.string.widget_clock
        WidgetKind.Calendar -> R.string.widget_calendar
        WidgetKind.Battery -> R.string.widget_battery
        WidgetKind.Weather -> R.string.widget_weather
        WidgetKind.App -> R.string.widget_app
    },
)

/**
 * The widgets of a page, each in its place of the band. A place given another position slides
 * to it on a spring; the one being carried follows the finger instead.
 *
 * @param airborne id of the widget in front of the place being carried, if any.
 * @param carried centre of that place, in pixels from the page's corner; read while drawing.
 */
@Composable
internal fun WidgetBandView(
    widgets: List<HomeWidget>,
    geometry: BandGeometry,
    rowHeight: Dp,
    editing: Boolean,
    edit: () -> Float,
    airborne: String?,
    carried: () -> Offset,
    onRemove: (HomeWidget) -> Unit,
    onResize: (HomeWidget, WidgetSize) -> Boolean,
    onStack: (HomeWidget) -> Unit,
    onTap: (HomeWidget) -> Unit,
) {
    val slots = remember(widgets) { WidgetBand.slots(widgets) }
    val density = LocalDensity.current
    Box(Modifier.fillMaxWidth().height(with(density) { geometry.height.toDp() })) {
        slots.forEach { slot ->
            key(slot.front.id) {
                val pane = geometry.rect(slot)
                val place = rememberPlacement(pane.topLeft)
                val inAir = airborne == slot.front.id
                Box(
                    Modifier
                        // Carried, it passes over the others.
                        .zIndex(if (inAir) 1f else 0f)
                        .size(with(density) { DpSize(pane.width.toDp(), pane.height.toDp()) })
                        .graphicsLayer {
                            if (inAir) {
                                val center = carried()
                                translationX = center.x - size.width / 2f
                                translationY = center.y - size.height / 2f
                                scaleX = CARRIED_SCALE
                                scaleY = CARRIED_SCALE
                            } else {
                                translationX = place.value.x
                                translationY = place.value.y
                            }
                        },
                ) {
                    val members = remember(widgets, slot.front) { WidgetBand.stackOf(widgets, slot.front) }
                    WidgetCard(members, rowHeight, editing, edit, onRemove, onResize, onStack, onTap)
                }
            }
        }
    }
}

/** A widget being carried is drawn a little larger, as if lifted off the page. */
private const val CARRIED_SCALE = 1.04f

/**
 * One place in the band: a pane of glass with a widget in it, or a stack of them leafed through
 * with the finger, and in edit mode the marks to change it.
 *
 * @param members what stands here, in order; one widget, or a whole stack.
 */
@Composable
private fun WidgetCard(
    members: List<HomeWidget>,
    rowHeight: Dp,
    editing: Boolean,
    edit: () -> Float,
    onRemove: (HomeWidget) -> Unit,
    onResize: (HomeWidget, WidgetSize) -> Boolean,
    onStack: (HomeWidget) -> Unit,
    onTap: (HomeWidget) -> Unit,
) {
    val last = members.lastIndex
    val size = members[0].size
    val haptics = rememberHaptics()
    val position = rememberSpringValue(0f)
    // Both change only when a widget takes over from its neighbour, not with every frame.
    val lowest by remember(last) { derivedStateOf { floor(position.value).toInt().coerceIn(0, last) } }
    val nearest by remember(last) { derivedStateOf { position.value.roundToInt().coerceIn(0, last) } }
    val inView = members[nearest]

    var known by remember { mutableIntStateOf(members.size) }
    LaunchedEffect(members.size) {
        when {
            // A widget just stacked here is shown at once: it is what the user asked for.
            members.size > known -> position.animateTo(last.toFloat(), LucentSprings.snappy())

            position.target > last -> position.snapTo(last.toFloat())
        }
        known = members.size
    }

    val name = widgetName(inView.kind)
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .then(if (last > 0) Modifier.leafing(position, members.size) { haptics.tick() } else Modifier),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .semantics { contentDescription = name }
                    // Only a widget with something to do on a tap answers one.
                    .then(
                        if (inView.kind.answersTaps && !editing) {
                            Modifier.pressable(pressedScale = 0.97f) { onTap(inView) }
                        } else {
                            Modifier
                        },
                    )
                    .glass(shape = { WidgetShape }, source = GlassSource.Wallpaper, castShadow = false),
            ) {
                val ink = if (LocalGlass.current.prefersLightContent(GlassRole.Regular)) Color.White else InkDark
                if (last == 0) {
                    WidgetFace(inView, size, ink)
                } else {
                    // One pane of glass stays put; what is written on it slides past.
                    Box(Modifier.fillMaxSize().clip(WidgetShape).stackDots(position, members.size, ink)) {
                        for (index in lowest..(lowest + 1).coerceAtMost(last)) {
                            val member = members[index]
                            key(member.id) {
                                Box(
                                    Modifier.fillMaxSize().graphicsLayer {
                                        translationY = (index - position.value) * this.size.height
                                    },
                                ) {
                                    WidgetFace(member, size, ink)
                                }
                            }
                        }
                    }
                }
            }
            // While arranging, a tap on a widget is not a tap on the empty page behind it.
            if (editing) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } })
        }
        if (editing) {
            RemoveMark(name, edit, onClick = { onRemove(inView) })
            if (members.size < WidgetBand.MAX_STACK) {
                StackMark(edit, Modifier.align(Alignment.TopEnd), onClick = { onStack(members[0]) })
            }
            ResizeCorner(inView, rowHeight, edit, onResize, Modifier.align(Alignment.BottomEnd))
        }
    }
}

/** What a widget shows on its pane, at [size]. */
@Composable
private fun WidgetFace(widget: HomeWidget, size: WidgetSize, ink: Color) {
    if (widget.kind == WidgetKind.App) AppWidgetPane(widget, ink) else WidgetContent(widget.kind, size, ink)
}

/** The mark that stacks another widget in the same place. */
@Composable
private fun StackMark(edit: () -> Float, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val description = stringResource(R.string.widget_stack_add)
    Box(
        modifier
            // Kept within the widget's width: the neighbour's own marks are just past the edge.
            .offset(y = (-6).dp)
            .graphicsLayer { alpha = edit().coerceIn(0f, 1f) }
            .semantics { contentDescription = description }
            .pressable(pressedScale = 0.85f, onClick = onClick)
            .size(RemoveSize)
            .drawBehind {
                drawCircle(Color(0xE6525258))
                val arm = this.size.width * 0.24f
                val stroke = 2.dp.toPx()
                drawLine(
                    Color.White,
                    Offset(center.x - arm, center.y),
                    Offset(center.x + arm, center.y),
                    stroke,
                    StrokeCap.Round,
                )
                drawLine(
                    Color.White,
                    Offset(center.x, center.y - arm),
                    Offset(center.x, center.y + arm),
                    stroke,
                    StrokeCap.Round,
                )
            },
    )
}

@Composable
private fun RemoveMark(name: String, edit: () -> Float, onClick: () -> Unit) {
    val description = stringResource(R.string.widget_remove, name)
    Box(
        Modifier
            .offset(x = (-6).dp, y = (-6).dp)
            .graphicsLayer { alpha = edit().coerceIn(0f, 1f) }
            .semantics { contentDescription = description }
            .pressable(pressedScale = 0.85f, onClick = onClick)
            .size(RemoveSize)
            .drawBehind {
                drawCircle(Color(0xE6525258))
                val arm = size.width * 0.24f
                drawLine(
                    color = Color.White,
                    start = Offset(center.x - arm, center.y),
                    end = Offset(center.x + arm, center.y),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            },
    )
}

/**
 * The corner a widget is resized by. Dragging it pulls the widget's corner along; the widget
 * takes the size nearest to where the corner is held, as soon as it gets there.
 */
@Composable
private fun ResizeCorner(
    widget: HomeWidget,
    rowHeight: Dp,
    edit: () -> Float,
    onResize: (HomeWidget, WidgetSize) -> Boolean,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    val current by rememberUpdatedState(widget)
    val resize by rememberUpdatedState(onResize)
    val pageWidth = LocalConfiguration.current.screenWidthDp.dp
    val description = stringResource(R.string.widget_resize)
    Box(
        modifier
            .offset(x = 4.dp, y = 4.dp)
            .graphicsLayer { alpha = edit().coerceIn(0f, 1f) }
            .semantics { contentDescription = description }
            .size(HandleSize)
            .pointerInput(widget.id) {
                var corner = Offset.Zero
                detectDragGestures(
                    onDragStart = {
                        // Where the corner is, measured from the widget's top-left corner.
                        val size = current.size
                        corner = Offset(
                            pageWidth.toPx() * if (size.halfWidth) 0.5f else 1f,
                            rowHeight.toPx() * size.rows,
                        )
                    },
                    onDrag = { change, drag ->
                        change.consume()
                        corner += drag
                        val rows = corner.y / rowHeight.toPx()
                        val wanted = when {
                            corner.x < pageWidth.toPx() * HALF_WIDTH_BELOW && rows < 3f -> WidgetSize.Small
                            rows < 3f -> WidgetSize.Medium
                            rows < 5f -> WidgetSize.Large
                            else -> WidgetSize.ExtraLarge
                        }
                        if (wanted != current.size && resize(current, wanted)) haptics.tick()
                    },
                )
            }
            .drawBehind {
                // A quarter ring hugging the corner, as on a window that can be stretched.
                val stroke = 3.dp.toPx()
                val inset = 9.dp.toPx()
                drawArc(
                    color = Color.White,
                    startAngle = 0f,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = Offset(-inset, -inset),
                    size = Size(size.width, size.height),
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
            },
    )
}

/**
 * The widgets on offer, as a sheet rising from the bottom: each one shown live, at its small
 * size. A tap adds it to the page in view.
 *
 * @param hasRoom the page can take one more widget; when it cannot, the sheet says so.
 * @param stacking the widget picked goes behind one already on the page, in the same place.
 */
@Composable
internal fun WidgetPicker(
    progress: SpringValue,
    kinds: List<WidgetKind>,
    providers: List<WidgetProvider>,
    hasRoom: Boolean,
    stacking: Boolean,
    onPick: (WidgetKind) -> Unit,
    onPickProvider: (WidgetProvider) -> Unit,
    onDismiss: () -> Unit,
) {
    val maxHeight = (LocalConfiguration.current.screenHeightDp * PICKER_MAX_HEIGHT).dp
    val colors = LocalLucentColors.current
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { onDismiss() } }
            .drawBehind { drawRect(Color.Black.copy(alpha = 0.2f * progress.value.coerceIn(0f, 1f))) },
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(12.dp)
                .fillMaxWidth()
                .glass(
                    shape = { PickerShape },
                    role = GlassRole.Thick,
                    layerBlock = {
                        val p = progress.value
                        translationY = lerp(48.dp.toPx(), 0f, p)
                        alpha = p.coerceIn(0f, 1f)
                    },
                )
                .pointerInput(Unit) { detectTapGestures { } }
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState())
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            BasicText(
                stringResource(if (stacking) R.string.widget_stack_title else R.string.widget_add_title),
                style = LucentType.title.copy(color = colors.onGlass),
            )
            if (!hasRoom) {
                BasicText(
                    stringResource(R.string.widget_no_room),
                    style = LucentType.body.copy(color = colors.onGlassMuted),
                )
            }
            // Two to a row, so that each is shown at about the size it will have on the page.
            kinds.chunked(PICKER_COLUMNS).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { kind ->
                        val name = widgetName(kind)
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .semantics { contentDescription = name }
                                .graphicsLayer { alpha = if (hasRoom) 1f else 0.4f }
                                .pressable(pressedScale = 0.95f, enabled = hasRoom) { onPick(kind) },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(PREVIEW_ASPECT)
                                    .drawBehind {
                                        val outline = PreviewShape.createOutline(size, layoutDirection, this)
                                        drawOutline(outline, colors.onGlass.copy(alpha = 0.09f))
                                    },
                            ) {
                                WidgetContent(kind, WidgetSize.Small, colors.onGlass)
                            }
                            Spacer(Modifier.height(6.dp))
                            BasicText(name, style = LucentType.caption.copy(color = colors.onGlass), maxLines = 1)
                        }
                    }
                    repeat(PICKER_COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            // The widgets of other apps, by app. The system draws those; here they are named.
            if (providers.isNotEmpty()) {
                BasicText(
                    stringResource(R.string.widget_from_apps),
                    style = LucentType.caption.copy(color = colors.onGlassMuted),
                )
                providers.forEach { provider ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer { alpha = if (hasRoom) 1f else 0.4f }
                            .pressable(pressedScale = 0.98f, enabled = hasRoom) { onPickProvider(provider) }
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ProviderPreview(provider)
                        Column(Modifier.weight(1f)) {
                            BasicText(
                                provider.label,
                                style = LucentType.bodyStrong.copy(color = colors.onGlass),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (provider.appLabel != provider.label) {
                                BasicText(
                                    provider.appLabel,
                                    style = LucentType.caption.copy(color = colors.onGlassMuted),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The picture its maker gives of another app's widget, on a small plate; the plate stays empty
 * until the picture is read, and when there is none to be had.
 */
@Composable
private fun ProviderPreview(provider: WidgetProvider) {
    val widgets = LocalAppWidgets.current
    val side = with(LocalDensity.current) { ProviderPreviewWidth.roundToPx() }
    val picture by produceState<ImageBitmap?>(null, provider.key, widgets) {
        value = withContext(Dispatchers.IO) { widgets?.preview(provider, side)?.asImageBitmap() }
    }
    Box(
        Modifier
            .size(ProviderPreviewWidth, ProviderPreviewHeight)
            .clip(ProviderPreviewShape)
            .drawBehind { drawRect(Color.White.copy(alpha = 0.14f)) }
            .padding(5.dp),
        contentAlignment = Alignment.Center,
    ) {
        picture?.let { Image(it, contentDescription = null, contentScale = ContentScale.Fit) }
    }
}

private val ProviderPreviewWidth = 76.dp
private val ProviderPreviewHeight = 56.dp
private val ProviderPreviewShape = RoundedRectangle(14.dp)
private const val PICKER_COLUMNS = 2
private const val PICKER_MAX_HEIGHT = 0.78f
private const val PREVIEW_ASPECT = 1.3f
private val PickerShape = RoundedRectangle(34.dp)
private val PreviewShape = RoundedRectangle(24.dp)

/** What a widget of [kind] shows at [size], drawn in [ink]. */
@Composable
internal fun WidgetContent(kind: WidgetKind, size: WidgetSize, ink: Color) {
    when (kind) {
        WidgetKind.Clock -> ClockWidget(size, ink)

        WidgetKind.Calendar -> CalendarWidget(size, ink)

        WidgetKind.Battery -> BatteryWidget(size, ink)

        WidgetKind.Weather -> WeatherWidget(size, ink)

        // Another app's widget is not drawn from its kind alone: see AppWidgetPane.
        WidgetKind.App -> Unit
    }
}

/** The time, refreshed every [everyMillis] on the boundary, and only while the screen is in front. */
@Composable
private fun rememberNow(everyMillis: Long): State<LocalDateTime> {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    return produceState(LocalDateTime.now(), everyMillis) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                value = LocalDateTime.now()
                delay(everyMillis - System.currentTimeMillis() % everyMillis)
            }
        }
    }
}

internal fun figures(size: Dp, weight: FontWeight = FontWeight.SemiBold, ink: Color) = TextStyle(
    fontFamily = Inter,
    fontWeight = weight,
    fontSize = size.value.sp,
    lineHeight = (size.value * 1.1f).sp,
    color = ink,
    fontFeatureSettings = "tnum",
)

@Composable
private fun ClockWidget(size: WidgetSize, ink: Color) {
    val now by rememberNow(everyMillis = 1000L)
    val accent = WidgetAccent
    val locale = LocalConfiguration.current.locales[0]
    BoxWithConstraints(Modifier.fillMaxSize().padding(14.dp)) {
        val dial = min(maxWidth, maxHeight)
        val face: @Composable (Modifier) -> Unit = { modifier ->
            Box(
                modifier.drawBehind {
                    val hands = WidgetMath.hands(now.hour, now.minute, now.second)
                    drawDial(ink, accent, hands)
                },
            )
        }
        if (size == WidgetSize.Small) {
            face(Modifier.align(Alignment.Center).size(dial))
        } else {
            val time = now.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale))
            val date = now.format(DateTimeFormatter.ofPattern("EEEE d MMMM", locale))
            if (size == WidgetSize.Medium) {
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(start = 6.dp)) {
                        BasicText(time, style = figures(dial * 0.36f, ink = ink), maxLines = 1)
                        Spacer(Modifier.height(2.dp))
                        BasicText(date, style = LucentType.body.copy(color = ink.copy(alpha = 0.78f)), maxLines = 1)
                    }
                    face(Modifier.size(dial))
                }
            } else {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    face(Modifier.weight(1f).aspectRatio(1f))
                    Spacer(Modifier.height(10.dp))
                    BasicText(time, style = figures(34.dp, ink = ink), maxLines = 1)
                    BasicText(date, style = LucentType.body.copy(color = ink.copy(alpha = 0.78f)), maxLines = 1)
                }
            }
        }
    }
}

private fun DrawScope.drawDial(ink: Color, accent: Color, hands: WidgetMath.Hands) {
    val radius = size.minDimension / 2f
    drawCircle(ink.copy(alpha = 0.10f), radius)
    for (tick in 0 until 12) {
        val major = tick % 3 == 0
        val angle = Math.toRadians(tick * 30.0)
        val direction = Offset(sin(angle).toFloat(), -cos(angle).toFloat())
        drawLine(
            color = ink.copy(alpha = if (major) 0.9f else 0.45f),
            start = center + direction * (radius * if (major) 0.80f else 0.86f),
            end = center + direction * (radius * 0.93f),
            strokeWidth = radius * if (major) 0.045f else 0.03f,
            cap = StrokeCap.Round,
        )
    }

    fun hand(degrees: Float, length: Float, width: Float, color: Color) {
        val angle = Math.toRadians(degrees.toDouble())
        val direction = Offset(sin(angle).toFloat(), -cos(angle).toFloat())
        drawLine(
            color,
            center - direction * (radius * 0.08f),
            center + direction * (radius * length),
            width,
            StrokeCap.Round,
        )
    }
    hand(hands.hour, 0.48f, radius * 0.075f, ink)
    hand(hands.minute, 0.72f, radius * 0.055f, ink)
    hand(hands.second, 0.78f, radius * 0.022f, accent)
    drawCircle(accent, radius * 0.045f)
}

@Composable
private fun CalendarWidget(size: WidgetSize, ink: Color) {
    val now by rememberNow(everyMillis = 60_000L)
    val today = now.toLocalDate()
    val accent = WidgetAccent
    val locale = LocalConfiguration.current.locales[0]
    val month = today.month.getDisplayName(DateTextStyle.FULL, locale)
    val agenda = LocalAgenda.current
    val zone = remember { ZoneId.systemDefault() }
    // What is still to come, as of this minute: an event that ends leaves the pane by itself.
    val coming = remember(agenda.events, now, zone) {
        Agenda.upcoming(agenda.events, now.atZone(zone).toInstant(), zone, MAX_EVENTS_SHOWN)
    }
    val muted = LucentType.caption.copy(color = ink.copy(alpha = 0.62f))
    val events: @Composable (Int, Modifier) -> Unit = { count, modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (coming.isEmpty()) BasicText(stringResource(R.string.calendar_nothing), style = muted, maxLines = 2)
            coming.take(count).forEach { EventLine(it, today, zone, locale, ink) }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp)) {
        // A narrow pane has no room for a weekday written out.
        val length = if (maxWidth < NARROW_PANE) DateTextStyle.SHORT else DateTextStyle.FULL
        val weekday = today.dayOfWeek.getDisplayName(length, locale).uppercase(locale)
        val figure = min(maxHeight * 0.5f, 56.dp)
        val day: @Composable (Modifier) -> Unit = { modifier ->
            Column(modifier) {
                BasicText(
                    weekday,
                    style = LucentType.caption.copy(color = accent, fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                )
                BasicText(today.dayOfMonth.toString(), style = figures(figure, ink = ink))
                val next = coming.firstOrNull()
                if (size == WidgetSize.Small && next != null) {
                    // On the small pane the next thing to come takes the month's place.
                    EventLine(next, today, zone, locale, ink)
                } else {
                    BasicText(month, style = LucentType.body.copy(color = ink.copy(alpha = 0.78f)), maxLines = 1)
                }
                // Said on the widget itself: this is where the user's leave is asked.
                if (!agenda.allowed) {
                    Spacer(Modifier.height(4.dp))
                    BasicText(stringResource(R.string.calendar_ask), style = muted, maxLines = 2)
                }
            }
        }
        when (size) {
            WidgetSize.Small -> day(Modifier.fillMaxSize())

            WidgetSize.Medium -> Row(Modifier.fillMaxSize()) {
                day(Modifier.weight(0.8f))
                if (agenda.allowed) {
                    events(MEDIUM_EVENTS, Modifier.weight(1.2f).fillMaxHeight())
                } else {
                    MonthGrid(today, locale, ink, accent, Modifier.weight(1.2f).fillMaxHeight())
                }
            }

            else -> Column(Modifier.fillMaxSize()) {
                BasicText(
                    text = "$month ${today.year}".replaceFirstChar { it.titlecase(locale) },
                    style = LucentType.title.copy(color = ink),
                    maxLines = 1,
                )
                Spacer(Modifier.height(10.dp))
                MonthGrid(today, locale, ink, accent, Modifier.fillMaxWidth().weight(1f))
                Spacer(Modifier.height(10.dp))
                if (agenda.allowed) {
                    events(if (size == WidgetSize.Large) LARGE_EVENTS else MAX_EVENTS_SHOWN, Modifier.fillMaxWidth())
                } else {
                    BasicText(stringResource(R.string.calendar_ask), style = muted, maxLines = 1)
                }
            }
        }
    }
}

/** What the calendar widget knows of the user's calendar. */
internal val LocalAgenda = staticCompositionLocalOf { AgendaState() }

private const val MEDIUM_EVENTS = 3
private const val LARGE_EVENTS = 2
private const val MAX_EVENTS_SHOWN = 5

/** One event: a bar in its calendar's colour, its title, and when it is. */
@Composable
private fun EventLine(event: CalendarEvent, today: LocalDate, zone: ZoneId, locale: Locale, ink: Color) {
    val hours = remember(locale) { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale) }
    val hour = Agenda.startTime(event, zone)?.let(hours::format) ?: stringResource(R.string.calendar_all_day)
    val whenText = when (Agenda.day(event, today, zone)) {
        AgendaDay.Today -> hour

        AgendaDay.Tomorrow -> stringResource(R.string.calendar_tomorrow, hour)

        AgendaDay.Later -> {
            val first = Agenda.firstDay(event, zone)
            val weekday = first.dayOfWeek.getDisplayName(DateTextStyle.SHORT, locale)
            "$weekday ${first.dayOfMonth} · $hour"
        }
    }
    val bar = if (event.color != 0) Color(event.color).copy(alpha = 1f) else WidgetAccent
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Box(
            Modifier.width(3.dp).fillMaxHeight().drawBehind {
                drawRoundRect(bar, cornerRadius = CornerRadius(this.size.width))
            },
        )
        Column(Modifier.weight(1f)) {
            BasicText(
                event.title.ifBlank { stringResource(R.string.calendar_untitled) },
                style = LucentType.caption.copy(color = ink, fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            BasicText(
                whenText,
                style = LucentType.caption.copy(color = ink.copy(alpha = 0.62f), fontFeatureSettings = "tnum"),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** A month in weeks, today marked. */
@Composable
private fun MonthGrid(today: LocalDate, locale: Locale, ink: Color, accent: Color, modifier: Modifier) {
    val firstDay = remember(locale) { WeekFields.of(locale).firstDayOfWeek }
    val weeks = remember(today.year, today.month, firstDay) { WidgetMath.monthGrid(today, firstDay) }
    val names = remember(firstDay, locale) {
        WidgetMath.weekDays(firstDay).map { it.getDisplayName(DateTextStyle.NARROW, locale).uppercase(locale) }
    }
    val cell = LucentType.caption.copy(color = ink, textAlign = TextAlign.Center, fontFeatureSettings = "tnum")
    Column(modifier, verticalArrangement = Arrangement.SpaceEvenly) {
        Row(Modifier.fillMaxWidth()) {
            names.forEach { BasicText(it, Modifier.weight(1f), style = cell.copy(color = ink.copy(alpha = 0.55f))) }
        }
        weeks.forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                week.forEach { number ->
                    val isToday = number == today.dayOfMonth
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        BasicText(
                            text = number?.toString().orEmpty(),
                            style = if (isToday) {
                                cell.copy(
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            } else {
                                cell
                            },
                            modifier = Modifier
                                .width(22.dp)
                                .drawBehind { if (isToday) drawCircle(accent, size.minDimension / 2f + 2.dp.toPx()) },
                        )
                    }
                }
            }
        }
    }
}

/** The battery as the system last reported it; listened to only while this is on screen. */
private class BatteryState(val percent: Int?, val charging: Boolean)

@Composable
private fun rememberBattery(): State<BatteryState> {
    val context = LocalContext.current.applicationContext
    val state = remember { mutableStateOf(BatteryState(null, false)) }
    DisposableEffect(context) {
        fun read(intent: Intent?) {
            if (intent == null) return
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            state.value = BatteryState(
                percent = WidgetMath.batteryPercent(
                    intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1),
                    intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1),
                ),
                charging =
                    status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL,
            )
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = read(intent)
        }
        // The system hands over the last known state at once, then every change.
        read(context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED)))
        onDispose { context.unregisterReceiver(receiver) }
    }
    return state
}

@Composable
private fun BatteryWidget(size: WidgetSize, ink: Color) {
    val battery by rememberBattery()
    val percent = battery.percent
    val low = percent != null && percent <= LOW_BATTERY && !battery.charging
    val color = when {
        battery.charging -> Color(0xFF34C759)
        low -> Color(0xFFFF5247)
        else -> ink
    }
    val label =
        stringResource(if (battery.charging) R.string.widget_battery_charging else R.string.widget_battery_level)
    BoxWithConstraints(Modifier.fillMaxSize().padding(14.dp)) {
        val ring = min(min(maxWidth, maxHeight), 150.dp)
        val gauge: @Composable (Modifier) -> Unit = { modifier ->
            Box(
                modifier.size(ring).drawBehind {
                    val stroke = this.size.minDimension * 0.11f
                    val inset = stroke / 2f
                    val arc = Size(this.size.width - stroke, this.size.height - stroke)
                    drawArc(ink.copy(alpha = 0.16f), 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(stroke))
                    if (percent != null) {
                        drawArc(
                            color = color,
                            startAngle = -90f,
                            sweepAngle = 360f * percent / 100f,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arc,
                            style = Stroke(stroke, cap = StrokeCap.Round),
                        )
                    }
                },
                contentAlignment = Alignment.Center,
            ) {
                // A phone that does not say how full it is gets a dash, not an invented number.
                BasicText(percent?.let { "$it %" } ?: "–", style = figures(ring * 0.24f, ink = ink), maxLines = 1)
            }
        }
        if (size == WidgetSize.Small) {
            gauge(Modifier.align(Alignment.Center))
        } else {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                gauge(Modifier)
                Spacer(Modifier.width(18.dp))
                Column {
                    BasicText(
                        stringResource(R.string.widget_battery),
                        style = LucentType.title.copy(color = ink),
                        maxLines = 1,
                    )
                    BasicText(label, style = LucentType.body.copy(color = ink.copy(alpha = 0.78f)), maxLines = 1)
                }
            }
        }
    }
}

private const val LOW_BATTERY = 20
