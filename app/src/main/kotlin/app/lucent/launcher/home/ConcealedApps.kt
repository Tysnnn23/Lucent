package app.lucent.launcher.home

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import app.lucent.launcher.R
import app.lucent.launcher.apps.AppEntry
import app.lucent.launcher.glass.GlassRole
import app.lucent.launcher.glass.glass
import app.lucent.launcher.icons.AppIcon
import app.lucent.launcher.motion.SpringValue
import app.lucent.launcher.ui.LocalLucentColors
import app.lucent.launcher.ui.LucentSwitch
import app.lucent.launcher.ui.LucentType
import com.kyant.shapes.RoundedRectangle

/**
 * Every installed app with a switch: on, the app is kept out of the pages, the dock, the app
 * library and search. It stays installed, and the system can still open it; this tidies, it
 * does not lock.
 *
 * @param apps every installed app, concealed or not, in alphabetical order.
 * @param concealed the keys of the apps kept out of sight.
 */
@Composable
internal fun ConcealedAppsSheet(
    progress: SpringValue,
    apps: List<AppEntry>,
    concealed: Set<String>,
    onToggle: (AppEntry, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalLucentColors.current
    val maxHeight = (LocalConfiguration.current.screenHeightDp * SHEET_MAX_HEIGHT).dp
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
                    shape = { ConcealedSheetShape },
                    role = GlassRole.Thick,
                    layerBlock = {
                        val p = progress.value
                        translationY = lerp(48.dp.toPx(), 0f, p)
                        alpha = p.coerceIn(0f, 1f)
                    },
                )
                .pointerInput(Unit) { detectTapGestures { } }
                .heightIn(max = maxHeight)
                .padding(horizontal = 18.dp)
                .padding(top = 18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BasicText(stringResource(R.string.concealed_title), style = LucentType.title.copy(color = colors.onGlass))
            BasicText(
                stringResource(R.string.concealed_body),
                style = LucentType.caption.copy(color = colors.onGlassMuted),
            )
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                items(apps, key = { it.key }) { app ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppIcon(app, 36.dp)
                        BasicText(
                            app.label,
                            style = LucentType.body.copy(color = colors.onGlass),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        LucentSwitch(
                            checked = app.key in concealed,
                            onCheckedChange = { onToggle(app, it) },
                        )
                    }
                }
            }
        }
    }
}

private const val SHEET_MAX_HEIGHT = 0.78f
private val ConcealedSheetShape = RoundedRectangle(34.dp)
