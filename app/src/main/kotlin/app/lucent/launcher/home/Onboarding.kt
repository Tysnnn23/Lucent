package app.lucent.launcher.home

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import app.lucent.launcher.R
import app.lucent.launcher.data.LucentSettings
import app.lucent.launcher.glass.GlassRole
import app.lucent.launcher.glass.glass
import app.lucent.launcher.icons.IconMode
import app.lucent.launcher.motion.LucentSprings
import app.lucent.launcher.motion.SpringValue
import app.lucent.launcher.motion.rememberSpringValue
import app.lucent.launcher.ui.LocalLucentColors
import app.lucent.launcher.ui.LucentSegmented
import app.lucent.launcher.ui.LucentType
import app.lucent.launcher.wallpaper.ShaderWallpaper
import app.lucent.launcher.wallpaper.Wallpaper
import com.kyant.shapes.RoundedRectangle

/** The steps of the first-run setup, in order. */
enum class OnboardingStep {
    /** What Lucent is. */
    Welcome,

    /** Wallpaper and the look of the icons, seen live on the home screen behind. */
    Look,

    /** Becoming the home screen. */
    Home,

    /** Not being put to sleep by the system: battery, starting by itself, the lock in recents. */
    KeepAlive,

    /** How Lucent answers to gestures and to the three buttons. */
    Navigation,

    /** The three gestures worth knowing, and out. */
    Ready,
    ;

    val isFirst: Boolean get() = this == entries.first()
    val isLast: Boolean get() = this == entries.last()

    /** The step after this one; the last one stays where it is. */
    fun next(): OnboardingStep = entries.getOrElse(ordinal + 1) { this }

    /** The step before this one; the first one stays where it is. */
    fun previous(): OnboardingStep = entries.getOrElse(ordinal - 1) { this }
}

/** What the setup can see of the phone, and the pages of the system it can open. */
data class DeviceStatus(
    val isDefaultHome: Boolean = false,
    val batteryUnrestricted: Boolean = false,
    val isMagicOs: Boolean = false,
    /** The user has let Lucent see which apps have notifications waiting. */
    val badgeAccess: Boolean = false,
)

/**
 * The first-run setup: a card of glass over the home screen, one step at a time. Every button
 * does something real; where only the user can act (the system's own pages), the button opens
 * the page and the card says what to do there.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Onboarding(
    progress: SpringValue,
    step: OnboardingStep,
    settings: LucentSettings,
    device: DeviceStatus,
    onSettings: ((LucentSettings) -> LucentSettings) -> Unit,
    onRequestDefaultHome: () -> Unit,
    onOpenBattery: () -> Unit,
    onOpenStartup: () -> Unit,
    onStep: (OnboardingStep) -> Unit,
    onDone: () -> Unit,
) {
    val colors = LocalLucentColors.current
    val title = LucentType.title.copy(color = colors.onGlass)
    val body = LucentType.body.copy(color = colors.onGlass)
    val caption = LucentType.caption.copy(color = colors.onGlassMuted)
    // Each step comes in on a spring of its own.
    val enter = rememberSpringValue(1f)
    LaunchedEffect(step) {
        enter.snapTo(0f)
        enter.animateTo(1f, LucentSprings.snappy())
    }

    Box(
        Modifier
            .fillMaxSize()
            // Setting up is deliberate: a tap beside the card does nothing.
            .pointerInput(Unit) { detectTapGestures { } }
            .drawBehind { drawRect(Color.Black.copy(alpha = 0.26f * progress.value.coerceIn(0f, 1f))) }
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glass(
                    shape = { OnboardingShape },
                    role = GlassRole.Thick,
                    layerBlock = {
                        val p = progress.value
                        translationY = lerp(60.dp.toPx(), 0f, p)
                        alpha = p.coerceIn(0f, 1f)
                    },
                )
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            StepDots(step, colors.onGlass)
            key(step) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            val p = enter.value
                            alpha = p.coerceIn(0f, 1f)
                            translationX = lerp(28.dp.toPx(), 0f, p)
                        }
                        .verticalScroll(rememberScrollState(), enabled = true)
                        .weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    when (step) {
                        OnboardingStep.Welcome -> {
                            BasicText(
                                stringResource(R.string.onboarding_welcome_title),
                                style = LucentType.display.copy(color = colors.onGlass),
                            )
                            BasicText(stringResource(R.string.onboarding_welcome_body), style = body)
                            BasicText(stringResource(R.string.onboarding_welcome_privacy), style = caption)
                        }

                        OnboardingStep.Look -> {
                            BasicText(stringResource(R.string.onboarding_look_title), style = title)
                            BasicText(stringResource(R.string.onboarding_look_body), style = body)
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
                            }
                            BasicText(stringResource(R.string.icons_title), style = caption)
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
                        }

                        OnboardingStep.Home -> {
                            BasicText(stringResource(R.string.onboarding_home_title), style = title)
                            BasicText(stringResource(R.string.onboarding_home_body), style = body)
                            if (device.isDefaultHome) {
                                Done(stringResource(R.string.default_home_active))
                            } else {
                                LucentButton(
                                    text = stringResource(R.string.default_home_action),
                                    primary = false,
                                    onClick = onRequestDefaultHome,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                BasicText(stringResource(R.string.onboarding_home_hint), style = caption)
                            }
                        }

                        OnboardingStep.KeepAlive -> {
                            BasicText(stringResource(R.string.onboarding_alive_title), style = title)
                            BasicText(stringResource(R.string.onboarding_alive_body), style = body)
                            if (device.batteryUnrestricted) {
                                Done(stringResource(R.string.onboarding_battery_done))
                            } else {
                                LucentButton(
                                    text = stringResource(R.string.onboarding_battery_action),
                                    primary = false,
                                    onClick = onOpenBattery,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                BasicText(stringResource(R.string.onboarding_battery_hint), style = caption)
                            }
                            LucentButton(
                                text = stringResource(R.string.onboarding_startup_action),
                                primary = false,
                                onClick = onOpenStartup,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            BasicText(
                                stringResource(
                                    if (device.isMagicOs) {
                                        R.string.onboarding_startup_hint_magic
                                    } else {
                                        R.string.onboarding_startup_hint
                                    },
                                ),
                                style = caption,
                            )
                            BasicText(stringResource(R.string.onboarding_recents_hint), style = caption)
                        }

                        OnboardingStep.Navigation -> {
                            BasicText(stringResource(R.string.onboarding_nav_title), style = title)
                            BasicText(stringResource(R.string.onboarding_nav_gestures), style = body)
                            BasicText(stringResource(R.string.onboarding_nav_buttons), style = body)
                            BasicText(stringResource(R.string.onboarding_nav_limit), style = caption)
                        }

                        OnboardingStep.Ready -> {
                            BasicText(stringResource(R.string.onboarding_ready_title), style = title)
                            Tip(stringResource(R.string.onboarding_tip_edit), body)
                            Tip(stringResource(R.string.onboarding_tip_search), body)
                            Tip(stringResource(R.string.onboarding_tip_library), body)
                            Tip(stringResource(R.string.onboarding_tip_menu), body)
                            BasicText(stringResource(R.string.onboarding_ready_again), style = caption)
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // The first step has nothing before it: there the quiet button leaves the setup.
                LucentButton(
                    text = stringResource(if (step.isFirst) R.string.onboarding_skip else R.string.onboarding_back),
                    primary = false,
                    onClick = { if (step.isFirst) onDone() else onStep(step.previous()) },
                    modifier = Modifier.weight(1f),
                )
                LucentButton(
                    text = stringResource(
                        when {
                            step.isFirst -> R.string.onboarding_start
                            step.isLast -> R.string.onboarding_finish
                            else -> R.string.onboarding_continue
                        },
                    ),
                    primary = true,
                    onClick = { if (step.isLast) onDone() else onStep(step.next()) },
                    modifier = Modifier.weight(1.4f),
                )
            }
        }
    }
}

/** Where in the setup this step is. */
@Composable
private fun StepDots(step: OnboardingStep, ink: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        OnboardingStep.entries.forEach { each ->
            val current = each == step
            Box(
                Modifier
                    .height(6.dp)
                    .width(if (current) 18.dp else 6.dp)
                    .drawBehind {
                        drawRoundRect(
                            color = ink.copy(alpha = if (current) 0.9f else 0.28f),
                            cornerRadius = CornerRadius(size.height / 2f),
                        )
                    },
            )
        }
    }
}

/** Something that is already as it should be. */
@Composable
private fun Done(text: String) {
    val colors = LocalLucentColors.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(18.dp).drawBehind {
                drawCircle(DoneGreen)
                val stroke = 2.dp.toPx()
                val w = size.width
                val elbow = Offset(w * 0.44f, w * 0.68f)
                drawLine(Color.White, Offset(w * 0.28f, w * 0.52f), elbow, stroke, StrokeCap.Round)
                drawLine(Color.White, elbow, Offset(w * 0.73f, w * 0.34f), stroke, StrokeCap.Round)
            },
        )
        Spacer(Modifier.width(10.dp))
        BasicText(text, style = LucentType.body.copy(color = colors.onGlass))
    }
}

@Composable
private fun Tip(text: String, style: TextStyle) {
    Row {
        BasicText("•", style = style)
        Spacer(Modifier.width(10.dp))
        BasicText(text, style = style)
    }
}

private val OnboardingShape = RoundedRectangle(36.dp)
private val DoneGreen = Color(0xFF34C759)
