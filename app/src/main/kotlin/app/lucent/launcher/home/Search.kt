package app.lucent.launcher.home

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import app.lucent.launcher.R
import app.lucent.launcher.apps.AppEntry
import app.lucent.launcher.glass.GlassRole
import app.lucent.launcher.glass.glass
import app.lucent.launcher.motion.SpringValue
import app.lucent.launcher.motion.pressable
import app.lucent.launcher.ui.LocalLucentColors
import app.lucent.launcher.ui.LucentType
import com.kyant.shapes.RoundedRectangle

private val FieldHeight = 50.dp
private val FieldShape = RoundedRectangle(25.dp)
private val ResultsShape = RoundedRectangle(30.dp)
private val SlideDistance = 28.dp

/**
 * App search over the receded home screen: suggestions (or matches) in a glass card at the
 * top, and the search field at the bottom, where the thumb is, riding on the keyboard.
 *
 * @param progress 0 closed, 1 open; follows the finger while the home screen is pulled down.
 * @param active the search is meant to be open (not merely passing through while dragged).
 * @param search returns the apps matching a query, best first.
 */
@Composable
internal fun SearchOverlay(
    progress: SpringValue,
    active: Boolean,
    suggestions: List<AppEntry>,
    search: (String) -> List<AppEntry>,
    onLaunch: (AppEntry, Rect?) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalLucentColors.current
    var query by remember { mutableStateOf("") }
    val results = remember(query, suggestions) { if (query.isBlank()) suggestions else search(query) }
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    // The keyboard comes up once search is really open and leaves as soon as it starts closing.
    LaunchedEffect(active) {
        if (active) {
            focus.requestFocus()
        } else {
            focusManager.clearFocus()
            keyboard?.hide()
        }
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
                        shape = { ResultsShape },
                        role = GlassRole.Thick,
                        layerBlock = {
                            val p = progress.value
                            alpha = p.coerceIn(0f, 1f)
                            translationY = lerp(-SlideDistance.toPx(), 0f, p)
                        },
                    )
                    // Taps on the card must not fall through to the dismissing scrim.
                    .pointerInput(Unit) { detectTapGestures { } }
                    .padding(horizontal = 12.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                BasicText(
                    text = stringResource(if (query.isBlank()) R.string.search_suggestions else R.string.search_apps),
                    style = LucentType.caption.copy(color = colors.onGlassMuted),
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
                if (results.isEmpty()) {
                    BasicText(
                        text = stringResource(R.string.search_empty),
                        style = LucentType.body.copy(color = colors.onGlass),
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                } else {
                    val labelStyle = LucentType.iconLabel.copy(color = colors.onGlass, shadow = null)
                    results.chunked(HOME_COLUMNS).forEach { row ->
                        Row(Modifier.fillMaxWidth()) {
                            repeat(HOME_COLUMNS) { column ->
                                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                    val app = row.getOrNull(column)
                                    if (app != null) {
                                        key(app.key) {
                                            LaunchableIcon(app, onLaunch)
                                            Spacer(Modifier.height(6.dp))
                                            IconLabel(app.label, Modifier.padding(horizontal = 2.dp), labelStyle)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.weight(1f))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(FieldHeight)
                    .glass(
                        shape = { FieldShape },
                        role = GlassRole.Thick,
                        layerBlock = {
                            val p = progress.value
                            alpha = p.coerceIn(0f, 1f)
                            translationY = lerp(SlideDistance.toPx(), 0f, p)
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
                            text = stringResource(R.string.search),
                            style = LucentType.body.copy(color = colors.onGlassMuted),
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = LucentType.body.copy(color = colors.onGlass, textAlign = TextAlign.Start),
                        cursorBrush = SolidColor(colors.accent),
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.None,
                            autoCorrectEnabled = false,
                            keyboardType = KeyboardType.Text,
                            imeAction = ImeAction.Go,
                        ),
                        // "Go" opens the best match, as tapping it would.
                        keyboardActions = KeyboardActions(
                            onGo = { if (query.isNotBlank()) results.firstOrNull()?.let { onLaunch(it, null) } },
                        ),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    )
                }
                if (query.isNotEmpty()) {
                    Spacer(Modifier.size(8.dp))
                    ClearButton(onClick = { query = "" })
                }
            }
        }
    }
}

/** A small round "x" that empties the search field. */
@Composable
private fun ClearButton(onClick: () -> Unit) {
    val colors = LocalLucentColors.current
    val description = stringResource(R.string.search_clear)
    Box(
        Modifier
            .semantics { contentDescription = description }
            .pressable(pressedScale = 0.88f, onClick = onClick)
            .size(22.dp)
            .drawBehind {
                drawCircle(colors.controlTrack)
                val arm = size.minDimension * 0.19f
                val stroke = 1.6.dp.toPx()
                drawLine(colors.onGlass, center - Offset(arm, arm), center + Offset(arm, arm), stroke, StrokeCap.Round)
                drawLine(
                    colors.onGlass,
                    center + Offset(-arm, arm),
                    center + Offset(arm, -arm),
                    stroke,
                    StrokeCap.Round,
                )
            },
    )
}

/** A magnifying glass drawn from a ring and a handle. */
@Composable
internal fun MagnifierGlyph(color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier.drawBehind {
            val stroke = size.minDimension * 0.13f
            val radius = size.minDimension * 0.33f
            val lens = Offset(size.width * 0.42f, size.height * 0.42f)
            drawCircle(color = color, radius = radius, center = lens, style = Stroke(width = stroke))
            val reach = radius * 0.7071f + stroke * 0.4f
            drawLine(
                color = color,
                start = lens + Offset(reach, reach),
                end = Offset(size.width * 0.9f, size.height * 0.9f),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        },
    )
}
