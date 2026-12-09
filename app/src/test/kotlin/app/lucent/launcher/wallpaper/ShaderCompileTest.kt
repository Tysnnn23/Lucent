package app.lucent.launcher.wallpaper

import android.graphics.RuntimeShader
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * AGSL is compiled at runtime: a typo would only show up as a crash on the device. This runs
 * every wallpaper shader through the real Skia compiler on the JVM.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ShaderCompileTest {
    @Test
    fun `every procedural wallpaper compiles and accepts its uniforms`() {
        for (wallpaper in ShaderWallpaper.entries) {
            val shader = try {
                RuntimeShader(wallpaper.source)
            } catch (e: IllegalArgumentException) {
                throw AssertionError("${wallpaper.name} does not compile: ${e.message}", e)
            }
            shader.setFloatUniform("iResolution", 1224f, 2700f)
            shader.setFloatUniform("iTime", 12.5f)
        }
    }
}
