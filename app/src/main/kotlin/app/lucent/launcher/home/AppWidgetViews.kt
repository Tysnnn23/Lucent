package app.lucent.launcher.home

import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.lucent.launcher.R
import app.lucent.launcher.ui.LucentType
import app.lucent.launcher.widgets.AppWidgets
import com.kyant.shapes.RoundedRectangle

/** The host of other apps' widgets; null where there is none, as in a preview. */
internal val LocalAppWidgets = staticCompositionLocalOf<AppWidgets?> { null }

/**
 * Another app's widget inside its pane of glass. The system draws it and keeps it up to date;
 * Lucent gives it its room and rounds its corners. A widget whose app is gone says so instead
 * of leaving an empty pane.
 */
@Composable
internal fun AppWidgetPane(widget: HomeWidget, ink: Color) {
    val widgets = LocalAppWidgets.current
    val context = LocalContext.current
    val view = remember(widget.appWidgetId, widgets) { widgets?.createView(context, widget.appWidgetId) }
    if (view == null) {
        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
            BasicText(
                stringResource(R.string.widget_app_gone),
                style = LucentType.caption.copy(color = ink.copy(alpha = 0.78f), textAlign = TextAlign.Center),
            )
        }
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize().padding(AppWidgetInset).clip(AppWidgetCorners)) {
        val width = maxWidth.value
        val height = maxHeight.value
        AndroidView(
            factory = {
                // A view has one parent at a time; this one may have had another page before.
                (view.parent as? ViewGroup)?.removeView(view)
                view.apply { setPadding(0, 0, 0, 0) }
            },
            modifier = Modifier.fillMaxSize(),
            // Told its room whenever that changes, so that it lays itself out for it.
            update = { widgets?.resize(it, width, height) },
        )
    }
}

private val AppWidgetInset = 6.dp
private val AppWidgetCorners = RoundedRectangle(24.dp)
