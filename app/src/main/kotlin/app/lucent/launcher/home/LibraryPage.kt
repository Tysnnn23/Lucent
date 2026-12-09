package app.lucent.launcher.home

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.util.lerp
import app.lucent.launcher.R
import app.lucent.launcher.apps.AppCategory
import app.lucent.launcher.apps.AppEntry
import app.lucent.launcher.glass.GlassRole
import app.lucent.launcher.glass.GlassSource
import app.lucent.launcher.glass.glass
import app.lucent.launcher.icons.AppIcon
import app.lucent.launcher.motion.SpringValue
import app.lucent.launcher.motion.pressable
import app.lucent.launcher.ui.LocalLucentColors
import app.lucent.launcher.ui.LucentType
import com.kyant.shapes.RoundedRectangle
import kotlin.math.roundToInt

private val CardShape = RoundedRectangle(34.dp)
private val CardGap = 14.dp
private val CardPadding = 16.dp
private val CardInnerGap = 10.dp
private val SheetShape = RoundedRectangle(38.dp)
private const val LIBRARY_COLUMNS = 2
private val EdgeFade = 14.dp

/** How small the apps gathered in a card's last cell are drawn. */
private const val MINI_SCALE = 0.44f

/** How much the screen is darkened behind an open shelf. */
private const val SHEET_SCRIM = 0.2f

/** Share of the screen's height an open shelf may take before it scrolls. */
private const val SHEET_MAX_HEIGHT = 0.72f

@Composable
internal fun libraryTitle(title: LibraryTitle): String = stringResource(
    when (title) {
        LibraryTitle.Suggestions -> R.string.library_suggestions

        LibraryTitle.Recent -> R.string.library_recent

        is LibraryTitle.Category -> when (title.category) {
            AppCategory.Social -> R.string.library_social
            AppCategory.Productivity -> R.string.library_productivity
            AppCategory.Entertainment -> R.string.library_entertainment
            AppCategory.Creativity -> R.string.library_creativity
            AppCategory.Games -> R.string.library_games
            AppCategory.Travel -> R.string.library_travel
            AppCategory.News -> R.string.library_news
            AppCategory.Shopping -> R.string.library_shopping
            AppCategory.Tools -> R.string.library_tools
            AppCategory.Other -> R.string.library_other
        }
    },
)

/**
 * The app library: the page after the last one, where every installed app is found on a
 * shelf of its kind, whether or not it has a place on the pages.
 *
 * @param lightText captions are written in white (over a dark wallpaper) rather than in ink.
 * @param onMenu an icon was held; the rect is where it is, in root coordinates.
 * @param onOpen the gathered apps of a shelf were tapped; the rect is where they are.
 */
@Composable
internal fun LibraryPage(
    sections: List<LibrarySection>,
    sidePadding: Dp,
    lightText: Boolean,
    onLaunch: (AppEntry, Rect?) -> Unit,
    onMenu: (AppEntry, Rect) -> Unit,
    onOpen: (LibrarySection, Rect) -> Unit,
) {
    val caption = if (lightText) LucentType.iconLabel else LucentType.iconLabelDark
    val heading = if (lightText) LucentType.folderTitle else LucentType.folderTitleDark
    Column(
        modifier = Modifier
            .fillMaxSize()
            // Shelves scrolling out of the page fade away instead of being cut by its edge.
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val fade = EdgeFade.toPx() / size.height
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.Transparent,
                        fade to Color.Black,
                        1f - fade to Color.Black,
                        1f to Color.Transparent,
                    ),
                    blendMode = BlendMode.DstIn,
                )
            }
            .verticalScroll(rememberScrollState())
            .padding(horizontal = sidePadding + 4.dp)
            .padding(top = EdgeFade),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        BasicText(
            text = stringResource(R.string.library_title),
            style = heading,
            modifier = Modifier.padding(start = 6.dp, top = 2.dp),
        )
        sections.chunked(LIBRARY_COLUMNS).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CardGap)) {
                repeat(LIBRARY_COLUMNS) { column ->
                    Box(Modifier.weight(1f)) {
                        val section = row.getOrNull(column)
                        if (section != null) {
                            key(section.id) { LibraryCard(section, caption, onLaunch, onMenu, onOpen) }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(EdgeFade))
    }
}

/**
 * One shelf as a glass card of four cells. Up to four apps are all shown large and open at a
 * tap; with more, the first three are, and the last cell gathers the next ones in miniature
 * and opens the whole shelf.
 */
@Composable
private fun LibraryCard(
    section: LibrarySection,
    caption: TextStyle,
    onLaunch: (AppEntry, Rect?) -> Unit,
    onMenu: (AppEntry, Rect) -> Unit,
    onOpen: (LibrarySection, Rect) -> Unit,
) {
    val title = libraryTitle(section.title)
    val gathers = section.apps.size > LIBRARY_HIGHLIGHTS
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .glass(shape = { CardShape }, source = GlassSource.Wallpaper, castShadow = false)
                .padding(CardPadding),
        ) {
            // The icons keep the size they have on the pages, unless the card is too narrow.
            val icon = min(LocalIconSize.current, (maxWidth - CardInnerGap) / 2)
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                repeat(2) { line ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        repeat(2) { column ->
                            val cell = line * 2 + column
                            val app = section.apps.getOrNull(cell)
                            when {
                                gathers && cell == LIBRARY_LARGE_ICONS -> GatheredApps(
                                    apps = section.apps.drop(LIBRARY_LARGE_ICONS).take(LIBRARY_SMALL_ICONS),
                                    size = icon,
                                    description = title,
                                    onClick = { onOpen(section, it) },
                                )

                                app != null -> key(app.key) { LibraryIcon(app, icon, onLaunch, onMenu) }

                                else -> Spacer(Modifier.size(icon))
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(7.dp))
        IconLabel(title, style = caption)
    }
}

/** An icon of the library: a tap opens the app, a hold opens its menu. */
@Composable
private fun LibraryIcon(
    app: AppEntry,
    size: Dp,
    onLaunch: (AppEntry, Rect?) -> Unit,
    onMenu: (AppEntry, Rect) -> Unit,
) {
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    AppIcon(
        app = app,
        size = size,
        modifier = Modifier
            .semantics { contentDescription = app.label }
            .pressable(
                onLongClick = { coordinates[0]?.takeIf { it.isAttached }?.let { onMenu(app, it.boundsInRoot()) } },
                onClick = { onLaunch(app, coordinates[0]?.takeIf { it.isAttached }?.boundsInWindow()) },
            )
            .onGloballyPositioned { coordinates[0] = it },
    )
}

/** Up to four apps in miniature, in the space of one icon. */
@Composable
private fun GatheredApps(apps: List<AppEntry>, size: Dp, description: String, onClick: (Rect) -> Unit) {
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    Layout(
        content = { apps.forEach { app -> key(app.key) { AppIcon(app, size) } } },
        modifier = Modifier
            .semantics { contentDescription = description }
            .onGloballyPositioned { coordinates[0] = it }
            .pressable(pressedScale = 0.92f) {
                coordinates[0]?.takeIf { it.isAttached }?.let { onClick(it.boundsInRoot()) }
            }
            .size(size),
    ) { measurables, constraints ->
        val placeables = measurables.map { it.measure(Constraints()) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            // Each miniature is the full icon scaled about its own corner, pushed so that the
            // four of them fill the cell edge to edge.
            val pitch = constraints.maxWidth * (1f - MINI_SCALE)
            placeables.forEachIndexed { index, placeable ->
                placeable.placeWithLayer((index % 2 * pitch).roundToInt(), (index / 2 * pitch).roundToInt()) {
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = MINI_SCALE
                    scaleY = MINI_SCALE
                }
            }
        }
    }
}

/**
 * A whole shelf, opened from its card: a glass sheet that grows out of the gathered icons and
 * lists every app of the shelf with its name.
 *
 * @param origin where the sheet grows from, in root coordinates.
 */
@Composable
internal fun LibrarySheet(
    progress: SpringValue,
    section: LibrarySection,
    origin: Rect,
    onLaunch: (AppEntry, Rect?) -> Unit,
    onMenu: (AppEntry, Rect) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalLucentColors.current
    val labelStyle = LucentType.iconLabel.copy(color = colors.onGlass, shadow = null)
    // Where the sheet itself is, to grow from the right point of it.
    val place = remember { arrayOf(Rect.Zero) }
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { onDismiss() } }
            .drawBehind { drawRect(Color.Black.copy(alpha = SHEET_SCRIM * progress.value.coerceIn(0f, 1f))) }
            .systemBarsPadding()
            .padding(12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight * SHEET_MAX_HEIGHT)
                .onGloballyPositioned { place[0] = it.boundsInRoot() }
                .glass(
                    shape = { SheetShape },
                    role = GlassRole.Thick,
                    layerBlock = {
                        val p = progress.value
                        val scale = lerp(0.25f, 1f, p)
                        val at = place[0]
                        if (at.width > 0f && at.height > 0f) {
                            transformOrigin = TransformOrigin(
                                ((origin.center.x - at.left) / at.width).coerceIn(0f, 1f),
                                ((origin.center.y - at.top) / at.height).coerceIn(0f, 1f),
                            )
                        }
                        scaleX = scale
                        scaleY = scale
                        alpha = (p * 1.6f).coerceIn(0f, 1f)
                    },
                )
                // Taps on the sheet must not fall through to the dismissing scrim.
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(top = 20.dp, bottom = 8.dp),
        ) {
            BasicText(
                text = libraryTitle(section.title),
                style = LucentType.title.copy(color = colors.onGlass),
                modifier = Modifier.padding(horizontal = 24.dp),
            )
            Spacer(Modifier.height(14.dp))
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 10.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                section.apps.chunked(HOME_COLUMNS).forEach { row ->
                    Row(Modifier.fillMaxWidth()) {
                        repeat(HOME_COLUMNS) { column ->
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                val app = row.getOrNull(column)
                                if (app != null) {
                                    key(app.key) {
                                        LibraryIcon(app, LocalIconSize.current, onLaunch, onMenu)
                                        Spacer(Modifier.height(6.dp))
                                        IconLabel(app.label, Modifier.padding(horizontal = 2.dp), labelStyle)
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}
