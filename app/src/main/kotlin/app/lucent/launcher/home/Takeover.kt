package app.lucent.launcher.home

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import app.lucent.launcher.R
import app.lucent.launcher.glass.GlassRole
import app.lucent.launcher.glass.glass
import app.lucent.launcher.icons.AppIcon
import app.lucent.launcher.migration.ImportedLayout
import app.lucent.launcher.motion.SpringValue
import app.lucent.launcher.ui.LocalLucentColors
import app.lucent.launcher.ui.LucentType
import com.kyant.shapes.RoundedRectangle

/** Where taking over the other launcher's arrangement stands. */
sealed interface TakeoverState {
    data object Idle : TakeoverState

    data object Reading : TakeoverState

    /** @property preview what the home screen becomes if the user says yes. */
    data class Ready(val imported: ImportedLayout, val preview: HomeLayout) : TakeoverState

    data class Refused(val launcher: String) : TakeoverState

    data object Unavailable : TakeoverState
}

/**
 * Shows what the phone's own launcher has on its home screen, page by page, and asks before
 * arranging Lucent the same way. When that launcher would not be read, says so.
 */
@Composable
internal fun TakeoverSheet(
    progress: SpringValue,
    state: TakeoverState,
    columns: Int,
    onApply: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalLucentColors.current
    val body = LucentType.body.copy(color = colors.onGlass)
    val caption = LucentType.caption.copy(color = colors.onGlassMuted)
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { onDismiss() } }
            .drawBehind { drawRect(Color.Black.copy(alpha = 0.22f * progress.value.coerceIn(0f, 1f))) },
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(12.dp)
                .fillMaxWidth()
                .glass(
                    shape = { TakeoverSheetShape },
                    role = GlassRole.Thick,
                    layerBlock = {
                        val p = progress.value
                        translationY = lerp(48.dp.toPx(), 0f, p)
                        alpha = p.coerceIn(0f, 1f)
                    },
                )
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val title = when (state) {
                is TakeoverState.Ready -> stringResource(R.string.takeover_title, state.imported.launcher)
                else -> stringResource(R.string.takeover_section)
            }
            BasicText(title, style = LucentType.title.copy(color = colors.onGlass))
            when (state) {
                TakeoverState.Idle, TakeoverState.Reading ->
                    BasicText(stringResource(R.string.takeover_reading), style = body)

                is TakeoverState.Refused -> {
                    BasicText(stringResource(R.string.takeover_refused, state.launcher), style = body)
                    LucentButton(stringResource(R.string.takeover_close), primary = false, onClick = onDismiss)
                }

                TakeoverState.Unavailable -> {
                    BasicText(stringResource(R.string.takeover_unavailable), style = body)
                    LucentButton(stringResource(R.string.takeover_close), primary = false, onClick = onDismiss)
                }

                is TakeoverState.Ready -> {
                    val imported = state.imported
                    val preview = state.preview
                    BasicText(
                        stringResource(R.string.takeover_summary, imported.apps, preview.pages.size, imported.folders),
                        style = body,
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        itemsIndexed(preview.pages) { _, page -> MiniPage(page, preview.dock, columns) }
                    }
                    if (imported.widgetsLeft > 0) {
                        BasicText(stringResource(R.string.takeover_widgets_left, imported.widgetsLeft), style = caption)
                    }
                    if (imported.unknownLeft > 0) {
                        BasicText(stringResource(R.string.takeover_unknown_left, imported.unknownLeft), style = caption)
                    }
                    BasicText(stringResource(R.string.takeover_replaces), style = caption)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        LucentButton(
                            stringResource(R.string.takeover_cancel),
                            primary = false,
                            onClick = onDismiss,
                            modifier = Modifier.weight(1f),
                        )
                        LucentButton(
                            stringResource(R.string.takeover_apply),
                            primary = true,
                            onClick = onApply,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

/** One page in small: its icons row by row, and the dock under them. */
@Composable
private fun MiniPage(page: List<HomeItem>, dock: List<HomeItem>, columns: Int) {
    val colors = LocalLucentColors.current
    Column(
        modifier = Modifier
            .background(colors.onGlass.copy(alpha = 0.08f), MiniPageShape)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(MiniGap),
    ) {
        val rows = page.chunked(columns)
        repeat(MINI_ROWS) { index -> MiniRow(rows.getOrNull(index).orEmpty(), columns) }
        Spacer(Modifier.height(2.dp))
        Box(Modifier.background(colors.onGlass.copy(alpha = 0.1f), MiniDockShape).padding(3.dp)) {
            MiniRow(dock, columns)
        }
    }
}

@Composable
private fun MiniRow(items: List<HomeItem>, columns: Int) {
    val colors = LocalLucentColors.current
    Row(horizontalArrangement = Arrangement.spacedBy(MiniGap)) {
        repeat(columns) { index ->
            when (val item = items.getOrNull(index)) {
                is HomeItem.App -> AppIcon(item.entry, MiniIcon)

                is HomeItem.Folder -> Box(
                    Modifier.size(MiniIcon).background(colors.onGlass.copy(alpha = 0.28f), MiniFolderShape),
                    contentAlignment = Alignment.Center,
                ) {
                    AppIcon(item.apps.first(), MiniIcon / 2)
                }

                null -> Spacer(Modifier.size(MiniIcon))
            }
        }
    }
}

/** As many rows as the tallest grid has: every miniature is the same height. */
private const val MINI_ROWS = 7
private val MiniIcon = 16.dp
private val MiniGap = 4.dp
private val MiniPageShape = RoundedRectangle(14.dp)
private val MiniDockShape = RoundedRectangle(8.dp)
private val MiniFolderShape = RoundedRectangle(5.dp)
private val TakeoverSheetShape = RoundedRectangle(34.dp)
