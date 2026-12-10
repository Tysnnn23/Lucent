package app.lucent.launcher.glass

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.BackdropEffectScope
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.colorControls
import com.kyant.backdrop.effects.runtimeShaderEffect
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.RoundedRectangularShape

/** What a glass surface looks through. */
enum class GlassSource {
    /** Wallpaper plus everything on the home screen: for surfaces floating above the grid. */
    Content,

    /** Wallpaper only: for glass that lives inside the grid itself (it cannot sample itself). */
    Wallpaper,
}

/**
 * Shared state of the glass system for one screen: the two live backdrops, the current
 * settings and tier, and the pre-blurred wallpaper used by the static tier.
 */
@Stable
class GlassEnvironment internal constructor(
    val contentBackdrop: LayerBackdrop,
    val wallpaperBackdrop: LayerBackdrop,
    settings: GlassSettings,
    quality: GlassQuality,
    dark: Boolean,
) {
    var settings by mutableStateOf(settings)
    var quality by mutableStateOf(quality)
    var dark by mutableStateOf(dark)

    /** Size of the area the wallpaper fills, in pixels. */
    var rootSize by mutableStateOf(IntSize.Zero)

    /** Low-resolution blurred wallpaper; null until the first snapshot is ready. */
    var staticImage by mutableStateOf<ImageBitmap?>(null)

    /** Whether floating glass shows a reflection that follows how the phone is tilted. */
    var glints by mutableStateOf(false)

    /**
     * Where that light falls, -1..1 each way. A lambda, read while drawing, so that the light
     * can ride a spring without anything being recomposed.
     */
    var tilt: () -> Offset = { Offset.Zero }

    /** Average brightness of the wallpaper, 0..1; a mid value until it has been measured. */
    var wallpaperLuminance by mutableStateOf(0.5f)

    /** Brightness of the wallpaper row by row, top to bottom; null until it has been measured. */
    var wallpaperRows by mutableStateOf<FloatArray?>(null)

    /**
     * Whether text written straight on the wallpaper, between two heights given as shares of
     * the screen, should be light. [dimmed] is how much a scrim over the wallpaper darkens it.
     */
    fun prefersLightTextAt(from: Float, to: Float, dimmed: Float = 0f): Boolean {
        val behind = wallpaperRows?.let { Luminance.band(it, from, to) } ?: wallpaperLuminance
        return Luminance.prefersLightContent(behind * (1f - dimmed.coerceIn(0f, 1f)))
    }

    /**
     * Whether glyphs on a surface of this [role] should be light. Follows what is actually
     * behind the glass rather than the system theme, so a dark wallpaper never ends up under
     * dark glyphs.
     */
    fun prefersLightContent(role: GlassRole): Boolean =
        Luminance.prefersLightContent(Luminance.ofSurface(wallpaperLuminance, spec(role)))

    /** True when glass set in the pages should draw [staticImage] while floating glass stays live. */
    val frozenInPages by derivedStateOf { quality == GlassQuality.Lite && staticImage != null }

    /** True when surfaces should draw [staticImage] instead of sampling live content. */
    val useStaticBackdrop by derivedStateOf {
        (settings.reduceTransparency || quality == GlassQuality.Static) && staticImage != null
    }

    private val specs = GlassRole.entries.map { role ->
        derivedStateOf {
            if (quality == GlassQuality.Static && staticImage == null) {
                // Until the static image exists a live blur stands in for it, without the
                // lens: a tier chosen to spare the phone must not start by compiling a shader.
                glassSpec(settings, GlassQuality.Lite, dark, role).withoutLens()
            } else {
                glassSpec(settings, quality, dark, role)
            }
        }
    }

    fun spec(role: GlassRole): GlassSpec = specs[role.ordinal].value

    internal val staticBackdrop: Backdrop = StaticBackdrop(this)
}

/** Draws the pre-blurred wallpaper, aligned with the real one, for the static tier. */
private class StaticBackdrop(private val environment: GlassEnvironment) : Backdrop {
    override val isCoordinatesDependent: Boolean = true

    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
    ) {
        val image = environment.staticImage ?: return
        val root = environment.rootSize
        if (coordinates == null || !coordinates.isAttached || root == IntSize.Zero) return
        val position = coordinates.positionInRoot()
        translate(-position.x, -position.y) {
            drawImage(image = image, dstSize = root, filterQuality = FilterQuality.Medium)
        }
    }
}

val LocalGlass = staticCompositionLocalOf<GlassEnvironment> {
    error("No GlassEnvironment provided; wrap the screen in ProvideGlass")
}

/**
 * The arguments are the state of the very first frame; later changes are pushed by assigning
 * the environment's properties. Starting from real values (not defaults) avoids a visible
 * "pop" of the glass on cold start.
 */
@Composable
fun rememberGlassEnvironment(settings: GlassSettings, quality: GlassQuality, dark: Boolean): GlassEnvironment {
    val content = rememberLayerBackdrop()
    val wallpaper = rememberLayerBackdrop()
    return remember(content, wallpaper) { GlassEnvironment(content, wallpaper, settings, quality, dark) }
}

@Composable
fun ProvideGlass(environment: GlassEnvironment, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalGlass provides environment, content = content)
}

/** Keeps what a surface draws with from one frame to the next, so steady frames allocate nothing. */
private class GlassDecor {
    val rim = Rim()
    val radii = FloatArray(4)
    private var shadowAlpha = Float.NaN
    private var shadow: Shadow? = null

    fun shadow(alpha: Float): Shadow {
        val cached = shadow
        if (cached != null && alpha == shadowAlpha) return cached
        shadowAlpha = alpha
        // Thrown a little downwards: the slab floats above the screen, lit from above.
        return Shadow(
            radius = 22f.dp,
            offset = DpOffset(0f.dp, 7f.dp),
            color = Color.Black.copy(alpha = alpha),
        ).also { shadow = it }
    }
}

private val SheenBrush = Brush.verticalGradient(
    0f to Color.White.copy(alpha = 0.09f),
    0.45f to Color.Transparent,
    1f to Color.White.copy(alpha = 0.03f),
)

/**
 * Turns the element into a piece of Lucent glass.
 *
 * All optics are read inside draw-phase lambdas, so dragging the transparency slider or
 * animating [shape] never recomposes the surface; it only re-records its layer.
 *
 * @param shape evaluated at draw time, so it may read animated state.
 * @param layerBlock transform applied to the whole surface; the backdrop is counter-transformed
 *   so what is seen through the glass stays put while the glass moves or scales.
 */
@Composable
fun Modifier.glass(
    shape: () -> Shape,
    role: GlassRole = GlassRole.Regular,
    source: GlassSource = GlassSource.Content,
    castShadow: Boolean = true,
    layerBlock: (GraphicsLayerScope.() -> Unit)? = null,
): Modifier {
    val environment = LocalGlass.current
    val decor = remember { GlassDecor() }
    val backdrop = when {
        environment.useStaticBackdrop -> environment.staticBackdrop

        source == GlassSource.Content -> environment.contentBackdrop

        // On the lighter tier, glass that is part of a page looks at the wallpaper blurred
        // once: a page can hold many such pieces, and each would blur its own on every frame.
        environment.frozenInPages -> environment.staticBackdrop

        else -> environment.wallpaperBackdrop
    }
    val live = backdrop !== environment.staticBackdrop
    val surface = drawBackdrop(
        backdrop = backdrop,
        shape = shape,
        effects = {
            val spec = environment.spec(role)
            if (live && !spec.static) {
                colorControls(brightness = spec.brightness, saturation = spec.saturation)
                blur(spec.blurRadiusDp.dp.toPx())
                if (spec.refractionHeightDp > 0f) {
                    val radii = cornerRadii(decor.radii)
                    // The band may not be deeper than the tightest corner, or it tears there.
                    val bevel = minOf(spec.refractionHeightDp.dp.toPx(), radii.min(), size.minDimension / 2f)
                    runtimeShaderEffect(LensShader.KEY, LensShader.source, LensShader.CONTENT) {
                        setFloatUniform("size", size.width, size.height)
                        setFloatUniform("offset", -padding, -padding)
                        setFloatUniform("radii", radii)
                        setFloatUniform("bevel", bevel)
                        // A shallow band bends less: a small button is a thin lens.
                        setFloatUniform(
                            "bend",
                            spec.refractionAmountDp.dp.toPx() * bevel / spec.refractionHeightDp.dp.toPx(),
                        )
                        setFloatUniform("spread", spec.dispersion)
                        setFloatUniform("light", LIGHT_X, LIGHT_Y)
                        setFloatUniform("glow", spec.edgeGlow)
                        setFloatUniform("shade", spec.edgeShade)
                    }
                }
            }
        },
        // The rim is drawn with the surface, along its real outline.
        highlight = null,
        shadow = if (castShadow) {
            { decor.shadow(environment.spec(role).shadowAlpha) }
        } else {
            null
        },
        layerBlock = layerBlock,
        onDrawSurface = {
            val spec = environment.spec(role)
            val l = spec.tintLuminance
            drawRect(Color(red = l, green = l, blue = l, alpha = spec.tintAlpha.coerceIn(0f, 1f)))
            drawRect(SheenBrush)
            with(decor.rim) { draw(shape(), spec.highlightAlpha) }
        },
    )
    // Only glass that floats above the screen answers the hand. Glass inside the grid is part
    // of what the floating glass looks through: a light moving on it would make the dock blur
    // its whole backdrop again on every frame.
    return if (source == GlassSource.Content) surface.glint(environment, shape) else surface
}

// The light comes from the top left, as it does for the rim.
private const val LIGHT_X = -0.7071f
private const val LIGHT_Y = -0.7071f

/** The four corner radii of the surface, in pixels: top left, top right, bottom right, bottom left. */
private fun BackdropEffectScope.cornerRadii(into: FloatArray): FloatArray {
    when (val shape = shape) {
        is RoundedRectangularShape -> {
            val corners = shape.corners(size, layoutDirection, this)
            into[0] = corners.topLeft
            into[1] = corners.topRight
            into[2] = corners.bottomRight
            into[3] = corners.bottomLeft
        }

        is CornerBasedShape -> {
            into[0] = shape.topStart.toPx(size, this)
            into[1] = shape.topEnd.toPx(size, this)
            into[2] = shape.bottomEnd.toPx(size, this)
            into[3] = shape.bottomStart.toPx(size, this)
        }

        else -> into.fill(size.minDimension / 2f)
    }
    val most = size.minDimension / 2f
    for (index in into.indices) into[index] = into[index].coerceIn(0f, most)
    return into
}
