package app.lucent.launcher

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.PixelCopy
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import app.lucent.launcher.data.LucentSettings
import app.lucent.launcher.data.SettingsStore
import app.lucent.launcher.glass.GlassSettings
import app.lucent.launcher.glass.QualityMode
import app.lucent.launcher.wallpaper.ShaderWallpaper
import app.lucent.launcher.wallpaper.Wallpaper
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Starts the real activity on the JVM and renders it through the hardware pipeline. This
 * catches the failures that otherwise only show on a phone: a crash at launch, a shader that
 * does not link, a layout that throws. Screenshots land in build/screenshots for inspection.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w408dp-h900dp-xxhdpi", application = FakeLucentApp::class)
class LaunchSmokeTest {
    private fun pump(millis: Long = 600) {
        shadowOf(Looper.getMainLooper()).idleFor(millis, TimeUnit.MILLISECONDS)
    }

    private fun capture(activity: MainActivity, name: String): Bitmap {
        val view = activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        var result = -1
        PixelCopy.request(activity.window, bitmap, { result = it }, Handler(Looper.getMainLooper()))
        pump(50)
        assertEquals("PixelCopy failed", PixelCopy.SUCCESS, result)
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return bitmap
    }

    private fun tap(activity: MainActivity, x: Float, y: Float) {
        val down = SystemClock.uptimeMillis()
        val view = activity.window.decorView
        view.dispatchTouchEvent(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, x, y, 0))
        pump(40)
        view.dispatchTouchEvent(MotionEvent.obtain(down, down + 40, MotionEvent.ACTION_UP, x, y, 0))
    }

    /**
     * The JVM renderer ships an older shader compiler than any Android 13+ device and cannot
     * build the library's refraction and rim shaders, so these runs use the static tier, which
     * needs neither. The live tiers can only be judged on hardware.
     */
    private fun seedSettings(wallpaper: Wallpaper) = runBlocking {
        SettingsStore(ApplicationProvider.getApplicationContext()).save(
            LucentSettings(
                glass = GlassSettings(transparency = 0.3f, qualityMode = QualityMode.Static),
                wallpaper = wallpaper,
            ),
        )
    }

    @Test
    fun `the home screen launches, renders, opens a folder and launches an app from it`() {
        seedSettings(Wallpaper.Procedural(ShaderWallpaper.Aurora))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val density = activity.resources.displayMetrics.density
                val launched = FakeLucentApp.launched.apply { clear() }
                pump()
                val home = capture(activity, "home")
                assertTrue("the wallpaper must have been drawn", distinctColors(home) > 8)

                // A dock icon launches its app.
                val height = activity.window.decorView.height
                tap(activity, 60f * density, height - 56f * density)
                pump(200)
                assertEquals("dock tap must launch exactly one app", 1, launched.size)

                // The folder sits in the second row, second column.
                tap(activity, 156f * density, 193f * density)
                pump(120)
                capture(activity, "folder-opening")
                pump(1500)
                capture(activity, "folder-open")

                // An app inside the open folder launches too.
                val before = launched.size
                tap(activity, 204f * density, 450f * density)
                pump(200)
                assertEquals("folder app tap must launch one app", before + 1, launched.size)

                // Tapping outside closes the folder again.
                tap(activity, 30f * density, 800f * density)
                pump(1500)
                capture(activity, "folder-closed")
            }
        }
    }

    @Test
    fun `the glass settings panel opens over a dark wallpaper`() {
        seedSettings(Wallpaper.Procedural(ShaderWallpaper.Abyss))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val density = activity.resources.displayMetrics.density
                val width = activity.window.decorView.width
                pump()
                // Settings button: top-right corner.
                tap(activity, width - 36f * density, 28f * density)
                pump(1500)
                capture(activity, "panel")
            }
        }
    }

    /**
     * A photo wallpaper can be snapshotted by the JVM renderer (shader wallpapers cannot), so
     * this is the run that exercises the static tier for real: the dock must show the
     * pre-blurred picture, aligned with the sharp one behind it.
     */
    @Test
    fun `the static tier draws the pre-blurred wallpaper behind glass`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val stripes = Bitmap.createBitmap(408, 900, Bitmap.Config.ARGB_8888).apply {
            for (y in 0 until height) {
                // Hard horizontal bands: blur is then obvious, and so is any misalignment.
                val color = if ((y / 30) % 2 == 0) BAND_BLUE else BAND_AMBER
                for (x in 0 until width) setPixel(x, y, color)
            }
        }
        File(context.filesDir, "wallpaper.jpg").outputStream().use {
            stripes.compress(Bitmap.CompressFormat.JPEG, 95, it)
        }
        seedSettings(Wallpaper.Image(version = 1))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                pump(1200)
                val shot = capture(activity, "static-photo")
                val density = activity.resources.displayMetrics.density
                // Below the grid, above the dock: the sharp wallpaper is one band colour or the other.
                val open = blendedShare(shot, x = (8 * density).toInt(), fromDp = 560, toDp = 740, density)
                // Inside the dock, between two icons: the bands have melted into each other.
                val dock = blendedShare(shot, x = shot.width / 2, fromDp = 800, toDp = 870, density)
                assertTrue("sharp wallpaper expected outside glass, blended share $open", open < 0.15f)
                assertTrue("blurred wallpaper expected behind the dock, blended share $dock", dock > 0.5f)
            }
        }
    }

    /** Share of a pixel column that is neither band colour, i.e. a blend of the two. */
    private fun blendedShare(bitmap: Bitmap, x: Int, fromDp: Int, toDp: Int, density: Float): Float {
        val bands = intArrayOf(BAND_BLUE, BAND_AMBER)
        val rows = (fromDp * density).toInt() until (toDp * density).toInt()
        val blended = rows.count { y ->
            val pixel = bitmap.getPixel(x, y)
            bands.none { band ->
                abs(Color.red(pixel) - Color.red(band)) < 40 &&
                    abs(Color.green(pixel) - Color.green(band)) < 40 &&
                    abs(Color.blue(pixel) - Color.blue(band)) < 40
            }
        }
        return blended.toFloat() / rows.count()
    }

    private fun distinctColors(bitmap: Bitmap): Int {
        val colors = HashSet<Int>()
        val stepX = (bitmap.width / 24).coerceAtLeast(1)
        val stepY = (bitmap.height / 24).coerceAtLeast(1)
        for (y in 0 until bitmap.height step stepY) {
            for (x in 0 until bitmap.width step stepX) colors += bitmap.getPixel(x, y)
        }
        return colors.size
    }

    private companion object {
        const val BAND_BLUE = 0xFF1565C0.toInt()
        const val BAND_AMBER = 0xFFFFC107.toInt()
    }
}
