package app.lucent.launcher

import android.Manifest
import android.app.role.RoleManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.provider.CalendarContract
import android.provider.Settings
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.PixelCopy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import app.lucent.launcher.calendar.CalendarEvent
import app.lucent.launcher.data.GridSettings
import app.lucent.launcher.data.IconScale
import app.lucent.launcher.data.LayoutStore
import app.lucent.launcher.data.LucentSettings
import app.lucent.launcher.data.MotionSettings
import app.lucent.launcher.data.SettingsStore
import app.lucent.launcher.glass.GlassSettings
import app.lucent.launcher.glass.LensShader
import app.lucent.launcher.glass.QualityMode
import app.lucent.launcher.home.HomeItem
import app.lucent.launcher.home.HomeViewModel
import app.lucent.launcher.home.HomeWidget
import app.lucent.launcher.home.LayoutCodec
import app.lucent.launcher.home.OnboardingStep
import app.lucent.launcher.home.StoredItem
import app.lucent.launcher.home.StoredLayout
import app.lucent.launcher.home.TakeoverState
import app.lucent.launcher.home.WidgetBand
import app.lucent.launcher.home.WidgetKind
import app.lucent.launcher.home.WidgetSize
import app.lucent.launcher.home.holds
import app.lucent.launcher.home.toStored
import app.lucent.launcher.icons.IconMode
import app.lucent.launcher.icons.IconPackInfo
import app.lucent.launcher.icons.IconStyle
import app.lucent.launcher.icons.IconTone
import app.lucent.launcher.migration.ForeignItem
import app.lucent.launcher.migration.ForeignRead
import app.lucent.launcher.notifications.Badges
import app.lucent.launcher.wallpaper.ShaderWallpaper
import app.lucent.launcher.wallpaper.Wallpaper
import app.lucent.launcher.weather.PositionStatus
import app.lucent.launcher.weather.WeatherPlace
import app.lucent.launcher.widgets.fakeWidget
import java.io.File
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer

/**
 * Starts the real activity on the JVM and renders it through the hardware pipeline. This
 * catches the failures that otherwise only show on a phone: a crash at launch, a shader that
 * does not link, a layout that throws. Screenshots land in build/screenshots for inspection.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w408dp-h900dp-xxhdpi", application = FakeLucentApp::class)
class LaunchSmokeTest {
    /**
     * From here on frames are delivered one at a time as the test's clock advances, like on a
     * display. Left to itself the test runtime runs frames for as long as anything animates,
     * which never ends once something animates for good (the shiver of icons in edit mode).
     * The activity itself has to be started before this: its first frame is needed at once.
     */
    private fun deliverFramesOnTheClock() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(FRAME_MILLIS))
    }

    /** The renderer on a computer only reads the older spelling of the glass shader. */
    @Before
    fun speakTheRenderersDialect() {
        LensShader.legacySampling = true
    }

    @After
    fun restoreFrames() {
        ShadowChoreographer.reset()
    }

    /** Lets [millis] of the app's time pass, frame by frame. */
    private fun pump(millis: Long = 2000) {
        val looper = shadowOf(Looper.getMainLooper())
        repeat((millis / FRAME_MILLIS).toInt().coerceAtLeast(1)) {
            looper.idleFor(FRAME_MILLIS, TimeUnit.MILLISECONDS)
        }
    }

    /**
     * Lets the wallpaper be measured and blurred. That starts with the wallpaper's first real
     * draw, which on the JVM only a capture provokes, and ends on another thread, in real
     * time, which the frame clock does not provide.
     */
    private fun awaitWallpaperMeasured(activity: MainActivity) {
        capture(activity, "warm-up")
        repeat(8) {
            Thread.sleep(50)
            pump(100)
        }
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
    private fun seedSettings(
        wallpaper: Wallpaper,
        onboardingDone: Boolean = true,
        folder: Boolean = false,
        parallax: Boolean = true,
        grid: GridSettings = GridSettings(),
        icons: IconStyle = IconStyle(),
        widgets: List<Pair<Int, HomeWidget>> = emptyList(),
        weatherPlace: WeatherPlace? = null,
        showBadges: Boolean = false,
        quality: QualityMode = QualityMode.Static,
        transparency: Float = 0.3f,
    ) = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = LucentSettings(
            glass = GlassSettings(transparency = transparency, qualityMode = quality),
            wallpaper = wallpaper,
            motion = MotionSettings(parallax = parallax),
            grid = grid,
            icons = icons,
            weatherPlace = weatherPlace,
            showBadges = showBadges,
            onboardingDone = onboardingDone,
        )
        // Stores outlive a test in this JVM, so every run states the arrangement it starts from:
        // four docked apps, the rest in order, optionally with a folder in the sixth cell.
        val loose = (4 until if (folder) 61 else 70).map { StoredItem.App(appKey(it)) }
        val page = if (folder) {
            loose.take(5) + StoredItem.Folder("seed", null, (61 until 70).map(::appKey)) + loose.drop(5)
        } else {
            loose
        }
        val layout = StoredLayout((0 until 4).map { StoredItem.App(appKey(it)) }, listOf(page), widgets = widgets)
        // The previous test's screen saves its state as it closes, on another thread, and that
        // write can land after this one. Written until it is seen to have stuck.
        for (attempt in 1..SEED_ATTEMPTS) {
            SettingsStore(context).save(settings)
            LayoutStore(context).save(layout)
            Thread.sleep(SEED_SETTLE_MILLIS)
            val stuck = SettingsStore(context).settings.first() == settings && LayoutStore(context).load() == layout
            if (stuck) break
        }
    }

    private fun appKey(index: Int) = "fake.app$index/.Main@${Process.myUserHandle().hashCode()}"

    /**
     * What the store holds once the arrangement on screen has reached it. A change is written
     * after a pause, on another thread, so reading at once would race the write.
     */
    private fun storedLayout(activity: MainActivity): StoredLayout {
        val store = LayoutStore(ApplicationProvider.getApplicationContext())
        val expected = ViewModelProvider(activity)[HomeViewModel::class.java].arranged()?.let(LayoutCodec::encode)
        var stored = runBlocking { store.load() }
        var attempts = 0
        while (stored?.let(LayoutCodec::encode) != expected && attempts < STORE_ATTEMPTS) {
            Thread.sleep(50)
            pump(120)
            stored = runBlocking { store.load() }
            attempts++
        }
        return stored!!
    }

    /** The same for the settings: read once what is on screen has been written. */
    private fun storedSettings(activity: MainActivity): LucentSettings {
        val store = SettingsStore(activity)
        val expected = ViewModelProvider(activity)[HomeViewModel::class.java].settings.value
        var stored = runBlocking { store.settings.first() }
        var attempts = 0
        while (stored != expected && attempts < STORE_ATTEMPTS) {
            Thread.sleep(50)
            pump(120)
            stored = runBlocking { store.settings.first() }
            attempts++
        }
        return stored
    }

    /**
     * Picks up what is at [from] and carries it to [to]. Holds and dwell times are measured
     * partly on the real clock and partly on the frame clock, so both are made to pass.
     */
    private fun carry(activity: MainActivity, from: Pair<Float, Float>, to: Pair<Float, Float>, steps: Int = 10) {
        val down = SystemClock.uptimeMillis()
        val view = activity.window.decorView
        view.dispatchTouchEvent(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, from.first, from.second, 0))
        repeat(5) {
            Thread.sleep(60)
            pump(20)
        }
        for (step in 1..steps) {
            pump(16)
            val x = from.first + (to.first - from.first) * step / steps
            val y = from.second + (to.second - from.second) * step / steps
            view.dispatchTouchEvent(MotionEvent.obtain(down, down + 300 + 16L * step, MotionEvent.ACTION_MOVE, x, y, 0))
        }
        // Resting over the target long enough for the others to make room.
        pump(500)
        view.dispatchTouchEvent(MotionEvent.obtain(down, down + 1200, MotionEvent.ACTION_UP, to.first, to.second, 0))
    }

    /**
     * Picks something up at the first of [points] and carries it through the others, resting
     * [rest] milliseconds at each: long enough for a page to turn or for others to make room.
     */
    private fun carryVia(activity: MainActivity, vararg points: Pair<Float, Float>, rest: Long = 900) {
        val down = SystemClock.uptimeMillis()
        val view = activity.window.decorView
        var at = points.first()
        var clock = down
        view.dispatchTouchEvent(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, at.first, at.second, 0))
        repeat(5) {
            Thread.sleep(60)
            pump(20)
        }
        clock += 300
        for (point in points.drop(1)) {
            for (step in 1..8) {
                pump(16)
                clock += 16
                val x = at.first + (point.first - at.first) * step / 8
                val y = at.second + (point.second - at.second) * step / 8
                view.dispatchTouchEvent(MotionEvent.obtain(down, clock, MotionEvent.ACTION_MOVE, x, y, 0))
            }
            at = point
            pump(rest)
            clock += rest
        }
        view.dispatchTouchEvent(MotionEvent.obtain(down, clock + 16, MotionEvent.ACTION_UP, at.first, at.second, 0))
    }

    /** Holds a finger still long enough to be a long press. The timeout runs on the real clock. */
    private fun longPress(activity: MainActivity, x: Float, y: Float) {
        val down = SystemClock.uptimeMillis()
        val view = activity.window.decorView
        view.dispatchTouchEvent(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, x, y, 0))
        // The timeout is made of several real-clock waits, each resumed on the looper.
        repeat(12) {
            Thread.sleep(70)
            pump(20)
        }
        view.dispatchTouchEvent(MotionEvent.obtain(down, down + 900, MotionEvent.ACTION_UP, x, y, 0))
    }

    private fun type(activity: MainActivity, vararg keyCodes: Int) {
        for (code in keyCodes) {
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
            pump(60)
        }
    }

    private fun swipe(activity: MainActivity, fromX: Float, toX: Float, y: Float, steps: Int = 8) {
        val down = SystemClock.uptimeMillis()
        val view = activity.window.decorView
        view.dispatchTouchEvent(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, fromX, y, 0))
        for (step in 1..steps) {
            pump(16)
            val x = fromX + (toX - fromX) * step / steps
            view.dispatchTouchEvent(MotionEvent.obtain(down, down + 16L * step, MotionEvent.ACTION_MOVE, x, y, 0))
        }
        pump(16)
        view.dispatchTouchEvent(MotionEvent.obtain(down, down + 16L * (steps + 1), MotionEvent.ACTION_UP, toX, y, 0))
    }

    /** Share of sampled pixels that differ between two screenshots within a band of rows. */
    private fun difference(a: Bitmap, b: Bitmap, fromY: Int, toY: Int): Float {
        var total = 0
        var different = 0
        for (y in fromY until toY step 8) {
            for (x in 0 until a.width step 8) {
                total++
                if (a.getPixel(x, y) != b.getPixel(x, y)) different++
            }
        }
        return different.toFloat() / total
    }

    @Test
    fun `the home screen launches, renders, opens a folder and launches an app from it`() {
        seedSettings(Wallpaper.Procedural(ShaderWallpaper.Aurora), folder = true)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                deliverFramesOnTheClock()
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
                // A card grows out of the icon; the test's app never takes the screen, so
                // after the grace period the card must shrink back and leave no trace.
                val diving = capture(activity, "launch-dive")
                assertTrue("the opening must be visible", difference(home, diving, 0, height) > 0.1f)
                // The grace period runs on the real clock, not on the test's looper clock.
                Thread.sleep(1400)
                pump(3000)
                val surfaced = capture(activity, "launch-surfaced")
                assertTrue("the home screen must come back", difference(home, surfaced, 0, height) < 0.01f)

                // The folder sits in the second row, second column.
                tap(activity, 156f * density, 160f * density)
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
    fun `coming home folds the card into the icon and lands the icons in a wave`() {
        seedSettings(Wallpaper.Procedural(ShaderWallpaper.Aurora))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            var home: Bitmap? = null
            scenario.onActivity { activity ->
                deliverFramesOnTheClock()
                val density = activity.resources.displayMetrics.density
                pump()
                home = capture(activity, "return-home")
                FakeLucentApp.launched.clear()
                // The second icon of the second row opens its app.
                tap(activity, 156f * density, 152f * density)
                pump(100)
                assertTrue("the tap must open an app", FakeLucentApp.launched.isNotEmpty())
            }
            // The app takes the screen, then the user comes back.
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            scenario.onActivity { activity ->
                val height = activity.window.decorView.height
                val settled = home!!
                pump(48)
                val folding = capture(activity, "return-folding")
                assertTrue(
                    "the return must start from the card, not from a finished screen",
                    difference(settled, folding, 0, height) > 0.3f,
                )
                pump(160)
                capture(activity, "return-wave")
                pump(3000)
                val back = capture(activity, "return-settled")
                assertTrue("the home screen must settle as it was", difference(settled, back, 0, height) < 0.01f)
            }
        }
    }

    @Test
    fun `holding the wallpaper starts editing, and the settings open from there`() {
        seedSettings(Wallpaper.Procedural(ShaderWallpaper.Abyss))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                deliverFramesOnTheClock()
                val density = activity.resources.displayMetrics.density
                val height = activity.window.decorView.height
                val launched = FakeLucentApp.launched.apply { clear() }
                pump()
                val before = capture(activity, "edit-off")
                // A long press on empty space, here the gap between two columns of icons.
                longPress(activity, 109f * density, 420f * density)
                pump(1500)
                val editing = capture(activity, "edit-on")
                val barTop = height - (150 * density).toInt()
                val barBottom = height - (106 * density).toInt()
                assertTrue(
                    "edit controls must replace the pill",
                    difference(before, editing, barTop, barBottom) > 0.15f,
                )

                // Icons are not launched while editing.
                tap(activity, 61f * density, 52f * density)
                pump(300)
                assertEquals("a tap on an icon must not open it in edit mode", 0, launched.size)

                // "Settings", the leftmost control.
                tap(activity, 52f * density, height - 122f * density)
                pump(1500)
                val panel = capture(activity, "panel")
                assertTrue("the settings must open", difference(editing, panel, 0, height / 2) > 0.3f)
            }
        }
    }

    @Test
    fun `icons are rearranged by hand, make folders, and every step can be undone`() {
        seedSettings(Wallpaper.Procedural(ShaderWallpaper.Dune))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                deliverFramesOnTheClock()
                val density = activity.resources.displayMetrics.density
                val height = activity.window.decorView.height
                pump()
                val start = storedLayout(activity)
                assertEquals(appKey(4), (start.pages[0][0] as StoredItem.App).key)
                longPress(activity, 109f * density, 420f * density)
                pump(1000)

                // The first icon is carried to the third cell, left of its middle: the two
                // icons in between close ranks and it lands after them.
                val row = 52f * density
                carry(activity, from = 61f * density to row, to = 222f * density to row)
                pump(1500)
                capture(activity, "edit-reordered")
                val reordered = storedLayout(activity).pages[0].take(4)
                assertEquals(
                    listOf(5, 6, 4, 7).map { StoredItem.App(appKey(it)) },
                    reordered,
                )

                // The fourth icon is dropped on the middle of the third: they become a folder.
                carry(activity, from = 346f * density to row, to = 251f * density to row)
                pump(1500)
                capture(activity, "edit-folder-made")
                val folder = storedLayout(activity).pages[0][2] as StoredItem.Folder
                assertEquals(listOf(appKey(4), appKey(7)), folder.keys)

                // Undo, twice: the arrangement is back to where it started.
                tap(activity, 213f * density, height - 122f * density)
                pump(800)
                assertEquals(reordered, storedLayout(activity).pages[0].take(4))
                tap(activity, 213f * density, height - 122f * density)
                pump(800)
                // Editing stores pages as they are shown, so only the order is compared.
                assertEquals(start.pages.flatten(), storedLayout(activity).pages.flatten())
                assertEquals(start.dock, storedLayout(activity).dock)

                // Redo brings the first step back, and "Done" leaves edit mode.
                tap(activity, 267f * density, height - 122f * density)
                pump(800)
                assertEquals(reordered, storedLayout(activity).pages[0].take(4))
                val editing = capture(activity, "edit-before-done")
                tap(activity, 363f * density, height - 122f * density)
                pump(1500)
                val done = capture(activity, "edit-done")
                val barTop = height - (150 * density).toInt()
                val barBottom = height - (106 * density).toInt()
                assertTrue("the pill must be back", difference(editing, done, barTop, barBottom) > 0.15f)
            }
        }
    }

    @Test
    fun `holding an icon opens its menu with the app's shortcuts and Lucent's actions`() {
        seedSettings(Wallpaper.Procedural(ShaderWallpaper.Aurora))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                deliverFramesOnTheClock()
                val density = activity.resources.displayMetrics.density
                val height = activity.window.decorView.height
                val launched = FakeLucentApp.launched.apply { clear() }
                val shortcuts = FakeLucentApp.shortcutsLaunched.apply { clear() }
                val info = FakeLucentApp.infoShown.apply { clear() }
                pump()
                val home = capture(activity, "menu-closed")
                longPress(activity, 61f * density, 52f * density)
                pump(1500)
                val menu = capture(activity, "menu-open")
                assertEquals("holding an icon must not open the app", 0, launched.size)
                assertTrue("the menu must show", difference(home, menu, 0, height / 2) > 0.2f)

                // "App info", the third of Lucent's own rows.
                tap(activity, 150f * density, 318f * density)
                pump(1500)
                assertEquals(listOf(appKey(4)), info.map { it.key })
                val closed = capture(activity, "menu-after-info")
                assertTrue("the menu must close behind it", difference(home, closed, 0, height) < 0.01f)

                // The first row is the app's own first shortcut.
                longPress(activity, 61f * density, 52f * density)
                pump(1500)
                tap(activity, 150f * density, 123f * density)
                pump(300)
                assertEquals(listOf("new"), shortcuts)
            }
        }
    }

    @Test
    fun `a swipe turns the page and leaves the dock where it is`() {
        // With the wallpaper held still, nothing but the grid may change when a page turns.
        seedSettings(Wallpaper.Procedural(ShaderWallpaper.Dune), parallax = false)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                deliverFramesOnTheClock()
                val density = activity.resources.displayMetrics.density
                val height = activity.window.decorView.height
                pump(1500)
                val first = capture(activity, "page-1")
                swipe(activity, fromX = 330f * density, toX = 60f * density, y = 500f * density)
                pump(1500)
                val second = capture(activity, "page-2")
                val gridTop = (70 * density).toInt()
                val gridBottom = (740 * density).toInt()
                val dockTop = height - (100 * density).toInt()
                assertTrue("the grid must show another page", difference(first, second, gridTop, gridBottom) > 0.1f)
                assertTrue("the dock must not move", difference(first, second, dockTop, height) < 0.01f)

                // Swiping back returns to the first page.
                swipe(activity, fromX = 60f * density, toX = 330f * density, y = 500f * density)
                pump(1500)
                val back = capture(activity, "page-1-again")
                assertTrue("swiping back must restore the page", difference(first, back, gridTop, gridBottom) < 0.01f)
            }
        }
    }

    @Test
    fun `the wallpaper drifts against the pages and comes back with them`() {
        seedSettings(Wallpaper.Procedural(ShaderWallpaper.Dune))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                deliverFramesOnTheClock()
                val density = activity.resources.displayMetrics.density
                pump(1500)
                val first = capture(activity, "parallax-1")
                swipe(activity, fromX = 330f * density, toX = 60f * density, y = 500f * density)
                pump(1500)
                val second = capture(activity, "parallax-2")
                // Above the first row of icons there is only wallpaper.
                val skyBottom = (34 * density).toInt()
                assertTrue("the wallpaper must have moved", difference(first, second, 0, skyBottom) > 0.2f)

                swipe(activity, fromX = 60f * density, toX = 330f * density, y = 500f * density)
                pump(1500)
                val back = capture(activity, "parallax-1-again")
                assertTrue("and be back where it was", difference(first, back, 0, skyBottom) < 0.01f)
            }
        }
    }

    @Test
    fun `search opens from the pill and from a pull, and finds apps as they are typed`() {
        seedSettings(Wallpaper.Procedural(ShaderWallpaper.Aurora))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                deliverFramesOnTheClock()
                val density = activity.resources.displayMetrics.density
                val height = activity.window.decorView.height
                val launched = FakeLucentApp.launched.apply { clear() }
                pump(1500)
                val home = capture(activity, "search-closed")

                // The pill above the dock.
                tap(activity, 204f * density, height - 122f * density)
                pump(1500)
                val suggestions = capture(activity, "search-suggestions")
                assertTrue("the pill must open search", difference(home, suggestions, 0, height) > 0.3f)

                // "me" matches Messages and Météo first.
                type(activity, KeyEvent.KEYCODE_M, KeyEvent.KEYCODE_E)
                pump(600)
                val results = capture(activity, "search-results")
                assertTrue("typing must change the results", difference(suggestions, results, 0, height / 3) > 0.02f)

                // The first result launches and search closes behind it.
                tap(activity, 62f * density, 80f * density)
                pump(300)
                assertEquals("a result must launch its app", 1, launched.size)
                assertEquals("and it must be the best match", "Météo", launched.single().label)
                Thread.sleep(1400)
                pump(3000)
                val closed = capture(activity, "search-after-launch")
                assertTrue("search must be gone afterwards", difference(home, closed, 0, height) < 0.01f)

                // Pulling the home screen down opens it too.
                swipeDown(activity, x = 109f * density, fromY = 300f * density, toY = 560f * density)
                pump(1500)
                val pulled = capture(activity, "search-pulled")
                assertTrue("a pull must open search", difference(home, pulled, 0, height) > 0.3f)
            }
        }
    }

    private fun swipeDown(activity: MainActivity, x: Float, fromY: Float, toY: Float, steps: Int = 8) {
        val down = SystemClock.uptimeMillis()
        val view = activity.window.decorView
        view.dispatchTouchEvent(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, x, fromY, 0))
        for (step in 1..steps) {
            pump(16)
            val y = fromY + (toY - fromY) * step / steps
            view.dispatchTouchEvent(MotionEvent.obtain(down, down + 16L * step, MotionEvent.ACTION_MOVE, x, y, 0))
        }
        pump(16)
        view.dispatchTouchEvent(MotionEvent.obtain(down, down + 16L * (steps + 1), MotionEvent.ACTION_UP, x, toY, 0))
    }

    @Test
    fun `a first run walks through the setup, and every button of it does what it says`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        // Another app holds the home role, as on a phone where Lucent was just installed.
        shadowOf(context.getSystemService(RoleManager::class.java)).addAvailableRole(RoleManager.ROLE_HOME)
        seedSettings(Wallpaper.Procedural(ShaderWallpaper.Aurora), onboardingDone = false)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                deliverFramesOnTheClock()
                val density = activity.resources.displayMetrics.density
                val height = activity.window.decorView.height
                pump(1500)
                awaitWallpaperMeasured(activity)
                val model = ViewModelProvider(activity)[HomeViewModel::class.java]
                val started = shadowOf(activity)
                val next = 300f * density to height - 60f * density
                val back = 100f * density to height - 60f * density

                fun advance() {
                    tap(activity, next.first, next.second)
                    pump(1200)
                }
                val welcome = capture(activity, "setup-welcome")

                // The look: a wallpaper and an icon mode chosen here are the settings themselves.
                advance()
                val look = capture(activity, "setup-look")
                assertTrue("the next step replaces the first", difference(welcome, look, height / 2, height) > 0.1f)
                tap(activity, 204f * density, 792f * density)
                pump(800)
                assertEquals("the middle segment is the dark look", IconMode.Dark, model.settings.value?.icons?.mode)
                tap(activity, 119f * density, 646f * density)
                pump(800)
                assertEquals(
                    "the second swatch is the second wallpaper",
                    Wallpaper.Procedural(ShaderWallpaper.entries[1]),
                    model.settings.value?.wallpaper,
                )

                // Back, the quiet button, returns to the step before.
                val chosen = capture(activity, "setup-look-chosen")
                tap(activity, back.first, back.second)
                pump(1200)
                val again = capture(activity, "setup-back")
                assertTrue("back at the welcome", difference(chosen, again, height / 2, height) > 0.1f)
                advance()

                // Becoming the home screen asks the system, which is the only one who can say yes.
                advance()
                capture(activity, "setup-home")
                tap(activity, 204f * density, 750f * density)
                pump(600)
                assertEquals(
                    "android.app.role.action.REQUEST_ROLE",
                    started.nextStartedActivityForResult?.intent?.action,
                )

                // Staying awake: each button opens the system's page for it.
                advance()
                capture(activity, "setup-keepalive")
                tap(activity, 204f * density, 614f * density)
                pump(600)
                assertEquals(
                    Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS,
                    started.nextStartedActivity?.action,
                )
                tap(activity, 204f * density, 707f * density)
                pump(600)
                val launchPage = started.nextStartedActivity
                assertTrue(
                    "the launch page of the vendor, or failing that Lucent's own page",
                    launchPage?.component?.packageName?.endsWith("systemmanager") == true ||
                        launchPage?.action == Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                )

                advance()
                capture(activity, "setup-navigation")
                advance()
                capture(activity, "setup-ready")
                assertEquals("not done before its last button", false, model.settings.value?.onboardingDone)

                // "Done" leaves the setup for good: the dock is back, and it is remembered.
                advance()
                val after = capture(activity, "setup-after")
                assertTrue("the card is gone", difference(look, after, height / 2, height) > 0.3f)
                val stored = runBlocking { SettingsStore(context).settings.first() }
                assertTrue("and does not come back on the next start", stored.onboardingDone)
                assertEquals(IconMode.Dark, stored.icons.mode)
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
        val context = ApplicationProvider.getApplicationContext<Context>()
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
                deliverFramesOnTheClock()
                pump(1200)
                awaitWallpaperMeasured(activity)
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

    private fun photoWallpaper(color: (y: Int) -> Int) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val picture = Bitmap.createBitmap(408, 900, Bitmap.Config.ARGB_8888).apply {
            for (y in 0 until height) {
                val row = color(y)
                for (x in 0 until width) setPixel(x, y, row)
            }
        }
        File(context.filesDir, "wallpaper.jpg").outputStream().use {
            picture.compress(Bitmap.CompressFormat.JPEG, 95, it)
        }
    }

    /** Darkest and lightest pixel of a caption, read along the row through its middle. */
    private fun captionInk(shot: Bitmap, centerXDp: Float, yDp: Float, density: Float): Pair<Int, Int> {
        val y = (yDp * density).toInt()
        val from = ((centerXDp - 26f) * density).toInt()
        val to = ((centerXDp + 26f) * density).toInt()
        val lumas = (from..to).map { x ->
            val pixel = shot.getPixel(x, y)
            (Color.red(pixel) * 0.2126f + Color.green(pixel) * 0.7152f + Color.blue(pixel) * 0.0722f).toInt()
        }
        return lumas.min() to lumas.max()
    }

    @Test
    fun `captions are written in the ink that reads on their stretch of wallpaper`() {
        // Bright at the top, dark at the bottom: one screen needs both inks.
        photoWallpaper { y -> if (y < 450) 0xFFF4F1EA.toInt() else 0xFF14161C.toInt() }
        seedSettings(Wallpaper.Image(version = 2))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                deliverFramesOnTheClock()
                pump(1500)
                awaitWallpaperMeasured(activity)
                val shot = capture(activity, "captions-two-inks")
                val density = activity.resources.displayMetrics.density
                // First row's captions sit on the bright half, the last row's on the dark half.
                val (topDarkest, _) = captionInk(shot, centerXDp = 61f, yDp = 96f, density)
                val (_, bottomLightest) = captionInk(shot, centerXDp = 61f, yDp = 737f, density)
                assertTrue("dark ink expected on the bright half, darkest was $topDarkest", topDarkest < 90)
                assertTrue("light ink expected on the dark half, lightest was $bottomLightest", bottomLightest > 180)
            }
        }
    }

    @Test
    fun `the grid takes five columns, other icon sizes and no captions`() {
        seedSettings(
            Wallpaper.Procedural(ShaderWallpaper.Abyss),
            grid = GridSettings(columns = 5, iconSize = IconScale.Small, showLabels = false),
        )
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                deliverFramesOnTheClock()
                val density = activity.resources.displayMetrics.density
                val width = activity.window.decorView.width
                val launched = FakeLucentApp.launched.apply { clear() }
                pump(1500)
                capture(activity, "grid-five-small")
                // The fifth column of the first row holds the fifth app of the page.
                val cell = (width - 28f * density) / 5f
                tap(activity, 14f * density + cell * 4.5f, 48f * density)
                pump(200)
                assertEquals(listOf(appKey(8)), launched.map { it.key })
            }
        }
    }

    @Test
    fun `icons take the look that was chosen, and the settings offer the packs installed`() {
        seedSettings(Wallpaper.Procedural(ShaderWallpaper.Abyss), icons = IconStyle(IconMode.Tinted, tintHue = 150f))
        FakeLucentApp.iconPacks = listOf(IconPackInfo("pack.one", "Contours"), IconPackInfo("pack.two", "Pastel"))
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    deliverFramesOnTheClock()
                    val density = activity.resources.displayMetrics.density
                    val height = activity.window.decorView.height
                    val width = activity.window.decorView.width
                    pump(1500)
                    val shot = capture(activity, "icons-tinted")
                    // Every app's icon, whatever its own colour, is now drawn in the tint.
                    val cell = (width - 28f * density) / 4f
                    for (column in 0 until 4) {
                        val pixel = shot.getPixel(
                            (14f * density + cell * (column + 0.5f)).toInt(),
                            (52f * density).toInt(),
                        )
                        assertEquals("tint of the icon in column $column", 150f, IconTone.toHsv(pixel).first, 12f)
                    }

                    longPress(activity, 109f * density, 420f * density)
                    pump(1500)
                    tap(activity, 52f * density, height - 122f * density)
                    pump(1500)
                    capture(activity, "panel-icons")
                }
            }
        } finally {
            FakeLucentApp.iconPacks = emptyList()
        }
    }

    @Test
    fun `the app library follows the last page, opens its shelves, and takes apps off the home screen`() {
        seedSettings(Wallpaper.Procedural(ShaderWallpaper.Abyss))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                deliverFramesOnTheClock()
                val density = activity.resources.displayMetrics.density
                val width = activity.window.decorView.width.toFloat()
                val launched = FakeLucentApp.launched.apply { clear() }
                pump(1500)
                val lastPage = run {
                    repeat(2) {
                        swipe(activity, width * 0.8f, width * 0.2f, 300f * density)
                        pump(900)
                    }
                    capture(activity, "library-last-page")
                }
                swipe(activity, width * 0.8f, width * 0.2f, 300f * density)
                pump(900)
                val library = capture(activity, "library")
                assertTrue(
                    "the library is a page of its own",
                    difference(lastPage, library, 0, library.height / 2) > 0.3f,
                )

                // What the shelves hold is known to the screen's model; where they are drawn is
                // fixed: two cards to a row, four cells to a card.
                val shelves = ViewModelProvider(activity)[HomeViewModel::class.java].library.value

                fun cell(shelf: Int, cell: Int): Pair<Float, Float> {
                    val left = 18f + shelf % 2 * 193.3f + if (cell % 2 == 0) 46f else 132.7f
                    val top = 70f + shelf / 2 * 216.3f + if (cell < 2) 45f else 132f
                    return left * density to top * density
                }

                // The gathered icons open the whole shelf.
                val big = shelves.indexOfFirst { it.apps.size > 4 }
                assertTrue("a shelf with more than four apps is in view", big in 0 until 6)
                cell(big, 3).let { (x, y) -> tap(activity, x, y) }
                pump(1500)
                val sheet = capture(activity, "library-shelf")
                assertTrue("the shelf opens", difference(library, sheet, 0, sheet.height) > 0.3f)

                // Holding an icon of the shelf opens its menu, which can take the app off the
                // home screen. It stays installed, and stays in the library.
                val model = ViewModelProvider(activity)[HomeViewModel::class.java]
                val app = shelves[big].apps[0]
                assertTrue(model.layout.value.holds(app.key))
                longPress(activity, 68f * density, 358f * density)
                pump(1200)
                capture(activity, "library-menu")
                tap(activity, 153f * density, 529f * density)
                pump(1500)
                assertTrue("the app left the home screen", !model.layout.value.holds(app.key))
                assertEquals(setOf(app.key), model.layout.value.hidden)
                assertTrue("it is still in the library", model.library.value.any { shelf -> app in shelf.apps })
                assertEquals("and that is remembered", listOf(app.key), storedLayout(activity).hidden)

                // Back closes the shelf; a large icon of a card then opens its app.
                activity.onBackPressedDispatcher.onBackPressed()
                pump(1500)
                cell(0, 0).let { (x, y) -> tap(activity, x, y) }
                pump(300)
                assertEquals(listOf(shelves[0].apps[0].key), launched.map { it.key })
            }
        }
    }

    @Test
    fun `apps are put in order inside an open folder, and one carried out of it joins the pages`() {
        seedSettings(Wallpaper.Procedural(ShaderWallpaper.Abyss), folder = true)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                deliverFramesOnTheClock()
                val density = activity.resources.displayMetrics.density
                val model = ViewModelProvider(activity)[HomeViewModel::class.java]
                pump(1500)

                fun folder() = model.layout.value.pages[0].filterIsInstance<HomeItem.Folder>().single()
                val before = folder().apps.map { it.key }

                // Arranging starts with a hold on the folder; a tap then opens it.
                longPress(activity, 156f * density, 160f * density)
                pump(1200)
                tap(activity, 156f * density, 160f * density)
                pump(1500)
                capture(activity, "folder-order-open")

                // The first app, carried to the third place: the two it passes move up.
                carry(activity, 112f * density to 340f * density, 296f * density to 340f * density)
                pump(1500)
                capture(activity, "folder-order-moved")
                assertEquals(listOf(before[1], before[2], before[0]) + before.drop(3), folder().apps.map { it.key })

                // Carried past the edge of the panel, an app leaves the folder for the pages.
                val leaving = folder().apps[4].key
                carry(activity, 204f * density to 441f * density, 204f * density to 760f * density)
                pump(1500)
                assertEquals(before.size - 1, folder().apps.size)
                assertTrue(model.layout.value.pages.flatten().any { it.key == leaving })
            }
        }
    }

    @Test
    fun `an app hidden from the settings leaves the pages, the library and search, and comes back`() {
        seedSettings(Wallpaper.Procedural(ShaderWallpaper.Abyss))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                deliverFramesOnTheClock()
                val density = activity.resources.displayMetrics.density
                val model = ViewModelProvider(activity)[HomeViewModel::class.java]
                pump(1500)
                val height = activity.window.decorView.height
                // The fifth app by name: it stands on the first page.
                val app = model.apps.value[4]

                fun onHome() = model.layout.value.holds(app.key)

                fun inLibrary() = model.library.value.any { shelf -> shelf.apps.any { it.key == app.key } }
                assertTrue(onHome() && inLibrary() && app in model.search(app.label))

                // Settings, then down to "Choose hidden apps".
                longPress(activity, 109f * density, 420f * density)
                pump(1500)
                tap(activity, 52f * density, height - 122f * density)
                pump(1500)
                repeat(3) {
                    swipeDown(activity, 204f * density, 700f * density, 200f * density)
                    pump(900)
                }
                capture(activity, "concealed-panel")
                tap(activity, 120f * density, 365f * density)
                pump(1500)
                capture(activity, "concealed-sheet")

                // Its switch takes it out of everything Lucent shows, and that is remembered.
                tap(activity, 352f * density, 507f * density)
                pump(1500)
                assertFalse("gone from the pages", onHome())
                assertFalse("gone from the library", inLibrary())
                assertFalse("gone from search", app in model.search(app.label))
                assertFalse(app in model.apps.value)
                assertTrue("still listed, to be brought back", app in model.allApps.value)
                assertEquals(setOf(app.key), storedSettings(activity).concealedApps)
                capture(activity, "concealed-hidden")

                // The same switch lets it back in, after the last icon.
                tap(activity, 352f * density, 507f * density)
                pump(1500)
                assertTrue(inLibrary() && app in model.search(app.label))
                assertEquals(app.key, model.layout.value.pages.last().last().key)
            }
        }
    }

    @Test
    fun `the arrangement of the launcher the phone came with is previewed, taken over, and given back by undo`() {
        seedSettings(Wallpaper.Procedural(ShaderWallpaper.Abyss))

        fun theirs(id: Long, app: Int, container: Long, screen: Int, x: Int, y: Int) = ForeignItem(
            id,
            ForeignItem.Kind.App,
            container,
            screen,
            x,
            y,
            ComponentName("fake.app$app", "fake.app$app.Main"),
        )
        FakeLucentApp.otherLauncher = ForeignRead.Layout(
            "Vendor Home",
            (0 until 4).map { theirs(100L + it, 10 + it, ForeignItem.DOCK, it, it, 0) } +
                (0 until 6).map { theirs(200L + it, 20 + it, ForeignItem.DESKTOP, 0, it % 4, it / 4) } +
                ForeignItem(300, ForeignItem.Kind.Folder, ForeignItem.DESKTOP, 0, 2, 1, title = "Tools") +
                (0 until 3).map { theirs(310L + it, 30 + it, 300, 0, it, 0) } +
                ForeignItem(400, ForeignItem.Kind.Widget, ForeignItem.DESKTOP, 1, 0, 0) +
                (0 until 2).map { theirs(500L + it, 40 + it, ForeignItem.DESKTOP, 1, it, 2) },
        )
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                deliverFramesOnTheClock()
                val density = activity.resources.displayMetrics.density
                val model = ViewModelProvider(activity)[HomeViewModel::class.java]
                pump(1500)
                val height = activity.window.decorView.height
                val before = model.layout.value

                // Settings, then down to "Take over its arrangement".
                longPress(activity, 109f * density, 420f * density)
                pump(1500)
                tap(activity, 52f * density, height - 122f * density)
                pump(1500)
                repeat(3) {
                    swipeDown(activity, 204f * density, 700f * density, 200f * density)
                    pump(900)
                }
                capture(activity, "takeover-panel")
                tap(activity, 130f * density, TAKEOVER_BUTTON_Y * density)
                pump(1500)
                capture(activity, "takeover-preview")
                val ready = model.takeover.value as TakeoverState.Ready
                assertEquals("Vendor Home", ready.imported.launcher)
                assertEquals(1, ready.imported.widgetsLeft)
                assertEquals("nothing changes before the user says so", before, model.layout.value)

                // "Use it": their dock, their first page with its folder, then their second.
                tap(activity, 300f * density, TAKEOVER_APPLY_Y * density)
                pump(1500)
                capture(activity, "takeover-applied")
                val after = model.layout.value
                assertEquals((10 until 14).map(::appKey), after.dock.map { it.key })
                assertEquals((20 until 26).map(::appKey), after.pages[0].take(6).map { it.key })
                val folder = after.pages[0][6] as HomeItem.Folder
                assertEquals("Tools", folder.name)
                assertEquals((30 until 33).map(::appKey), folder.apps.map { it.key })
                assertEquals(listOf(appKey(40), appKey(41)), after.pages[1].take(2).map { it.key })
                assertEquals("every app is still on the home screen", 70, after.apps.size)
                assertEquals(TakeoverState.Idle, model.takeover.value)
                assertEquals(after.toStored(), storedLayout(activity))

                // One undo gives back what was there.
                model.undo()
                pump(600)
                assertEquals(before, model.layout.value)
            }
        }
    }

    @Test
    fun `a launcher that keeps its home screen to itself is named, and nothing changes`() {
        seedSettings(Wallpaper.Procedural(ShaderWallpaper.Abyss))
        FakeLucentApp.otherLauncher = ForeignRead.Refused("Vendor Home")
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                deliverFramesOnTheClock()
                val density = activity.resources.displayMetrics.density
                val model = ViewModelProvider(activity)[HomeViewModel::class.java]
                pump(1500)
                val height = activity.window.decorView.height
                val before = model.layout.value
                longPress(activity, 109f * density, 420f * density)
                pump(1500)
                tap(activity, 52f * density, height - 122f * density)
                pump(1500)
                repeat(3) {
                    swipeDown(activity, 204f * density, 700f * density, 200f * density)
                    pump(900)
                }
                tap(activity, 130f * density, TAKEOVER_BUTTON_Y * density)
                pump(1500)
                val told = capture(activity, "takeover-refused")
                assertEquals(TakeoverState.Refused("Vendor Home"), model.takeover.value)
                // "Close" closes.
                tap(activity, 70f * density, TAKEOVER_CLOSE_Y * density)
                pump(1500)
                val closed = capture(activity, "takeover-refused-closed")
                assertTrue("the sheet went away", difference(told, closed, height * 2 / 3, height - 40) > 0.2f)
                assertEquals(TakeoverState.Idle, model.takeover.value)
                assertEquals(before, model.layout.value)
            }
        }
    }

    @Test
    fun `a widget is carried to another place of its page, and to another page`() {
        seedSettings(
            Wallpaper.Procedural(ShaderWallpaper.Abyss),
            widgets = listOf(
                0 to HomeWidget("clock", WidgetKind.Clock, WidgetSize.Small),
                0 to HomeWidget("battery", WidgetKind.Battery, WidgetSize.Small),
                0 to HomeWidget("calendar", WidgetKind.Calendar, WidgetSize.Medium),
            ),
        )
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                deliverFramesOnTheClock()
                val density = activity.resources.displayMetrics.density
                val model = ViewModelProvider(activity)[HomeViewModel::class.java]
                pump(1500)
                awaitWallpaperMeasured(activity)
                val height = activity.window.decorView.height

                fun band(page: Int) = model.layout.value.widgetsOn(page).map { it.id }
                val icons = model.layout.value.pages.map { it.size }

                longPress(activity, 109f * density, 428f * density)
                pump(1500)
                capture(activity, "widget-move-start")

                // The clock, carried over the right half of its line: the battery takes its place.
                carry(activity, 114f * density to 112f * density, 300f * density to 112f * density)
                pump(1500)
                assertEquals(listOf("battery", "clock", "calendar"), band(0))
                assertEquals("no icon moved for that", icons, model.layout.value.pages.map { it.size })
                capture(activity, "widget-move-swapped")

                // The calendar, held at the right side of the screen until the page turns, then
                // let go at the top of the next page: it leaves this one for that one.
                carryVia(
                    activity,
                    204f * density to 320f * density,
                    400f * density to 320f * density,
                    204f * density to 200f * density,
                )
                pump(1500)
                capture(activity, "widget-move-paged")
                assertEquals(listOf("battery", "clock"), band(0))
                assertEquals(listOf("calendar"), band(1))
                assertEquals("its page gave two rows of icons to it", icons[1] - 8, model.layout.value.pages[1].size)

                // It can be undone like any other change, and "Done" keeps what was arranged.
                tap(activity, 213f * density, height - 122f * density)
                pump(1200)
                assertEquals(listOf("battery", "clock", "calendar"), band(0))
                tap(activity, 267f * density, height - 122f * density)
                pump(1200)
                tap(activity, 363f * density, height - 122f * density)
                pump(1500)
                assertEquals(
                    listOf(0 to "battery", 0 to "clock", 1 to "calendar"),
                    storedLayout(activity).widgets.map { (page, widget) ->
                        page to
                            widget.id
                    },
                )
            }
        }
    }

    @Test
    fun `widgets stacked in one place are leafed through, and the stack is changed while arranging`() {
        seedSettings(
            Wallpaper.Procedural(ShaderWallpaper.Abyss),
            widgets = listOf(
                0 to HomeWidget("clock", WidgetKind.Clock, WidgetSize.Small, stack = "s"),
                0 to HomeWidget("battery", WidgetKind.Battery, WidgetSize.Small, stack = "s"),
            ),
        )
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                deliverFramesOnTheClock()
                val density = activity.resources.displayMetrics.density
                val model = ViewModelProvider(activity)[HomeViewModel::class.java]
                pump(1500)
                awaitWallpaperMeasured(activity)
                val height = activity.window.decorView.height
                val bandEnd = (240 * density).toInt()
                val icons = model.layout.value.pages[0].size

                fun band() = model.layout.value.widgetsOn(0)
                assertEquals("both stand in one place, two rows high", 0, (icons + 2 * 4) % 4)
                assertEquals(2, WidgetBand.rows(band(), 7))
                val clock = capture(activity, "stack-clock")

                // A swipe up brings the next widget of the stack; search, which a pull on the
                // page opens, stays shut whichever way the stack is leafed.
                swipeDown(activity, 114f * density, 170f * density, 60f * density)
                pump(1500)
                val battery = capture(activity, "stack-battery")
                assertTrue("another widget shows", difference(clock, battery, 0, bandEnd) > 0.01f)
                assertTrue("nothing else moved", difference(clock, battery, bandEnd, height) < 0.002f)
                swipeDown(activity, 114f * density, 60f * density, 170f * density)
                pump(1500)
                val back = capture(activity, "stack-back")
                assertTrue("the first one is back", difference(clock, back, 0, height) < 0.004f)

                // While arranging, the "+" on the stack's corner offers one more for it.
                longPress(activity, 109f * density, 420f * density)
                pump(1500)
                tap(activity, 185f * density, 22f * density)
                pump(1500)
                capture(activity, "stack-picker")
                tap(activity, 294f * density, 620f * density)
                pump(1500)
                assertEquals(
                    listOf(WidgetKind.Clock, WidgetKind.Battery, WidgetKind.Calendar),
                    band().map { it.kind },
                )
                assertEquals("still one place", 1, WidgetBand.fronts(band()).size)
                assertEquals("no icon moved for it", icons, model.layout.value.pages[0].size)
                capture(activity, "stack-added")

                // The newcomer is the one in view, and the one the corner mark removes; then
                // the one behind it, which leaves the clock on its own.
                tap(activity, 37f * density, 22f * density)
                pump(1200)
                assertEquals(listOf(WidgetKind.Clock, WidgetKind.Battery), band().map { it.kind })
                tap(activity, 37f * density, 22f * density)
                pump(1200)
                assertEquals(listOf(HomeWidget("clock", WidgetKind.Clock, WidgetSize.Small)), band())

                tap(activity, 363f * density, height - 122f * density)
                pump(1500)
                assertEquals(listOf("Clock"), storedLayout(activity).widgets.map { (_, widget) -> widget.kind.name })
            }
        }
    }

    @Test
    fun `widgets stand above the icons of their page, and are added, resized and removed while arranging`() {
        seedSettings(
            Wallpaper.Procedural(ShaderWallpaper.Abyss),
            widgets = listOf(
                0 to HomeWidget("clock", WidgetKind.Clock, WidgetSize.Small),
                0 to HomeWidget("battery", WidgetKind.Battery, WidgetSize.Small),
            ),
        )
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                deliverFramesOnTheClock()
                val density = activity.resources.displayMetrics.density
                val launched = FakeLucentApp.launched.apply { clear() }
                val model = ViewModelProvider(activity)[HomeViewModel::class.java]
                pump(1500)
                awaitWallpaperMeasured(activity)
                val home = capture(activity, "widgets")
                val height = activity.window.decorView.height
                val perRow = 4

                fun band() = model.layout.value.widgetsOn(0)

                fun kinds() = band().map { it.kind to it.size }
                val whole = model.layout.value.pages[0].size + 2 * perRow
                assertEquals("two rows of the first page went to the widgets", 0, whole % perRow)

                // While arranging, the "+" of the edit bar offers the house widgets.
                longPress(activity, 109f * density, 420f * density)
                pump(1500)
                val editing = capture(activity, "widgets-edit")
                tap(activity, 139f * density, height - 122f * density)
                pump(1500)
                val picker = capture(activity, "widgets-picker")
                assertTrue("the picker rises", difference(editing, picker, height * 3 / 4, height) > 0.3f)

                // The calendar, second of the four on offer, joins the band below the first two.
                tap(activity, 294f * density, 620f * density)
                pump(1500)
                val small = WidgetSize.Small
                assertEquals(
                    listOf(WidgetKind.Clock to small, WidgetKind.Battery to small, WidgetKind.Calendar to small),
                    kinds(),
                )
                assertEquals("two more rows of icons moved on", whole - 4 * perRow, model.layout.value.pages[0].size)
                capture(activity, "widgets-added")

                // Its corner, dragged across the page, makes it as wide as the page.
                swipe(activity, 187f * density, 366f * density, 419f * density)
                pump(1200)
                assertEquals(WidgetSize.Medium, band().last().size)
                capture(activity, "widgets-resized")

                // The mark on a widget's corner removes it, and that can be undone.
                tap(activity, 37f * density, 22f * density)
                pump(1200)
                assertEquals(listOf(WidgetKind.Battery, WidgetKind.Calendar), band().map { it.kind })
                tap(activity, 213f * density, height - 122f * density)
                pump(1200)
                assertEquals(listOf(WidgetKind.Clock, WidgetKind.Battery, WidgetKind.Calendar), band().map { it.kind })

                // "Done"; the arrangement is remembered, and the first icon of the page is now
                // four rows down, where it opens its app.
                tap(activity, 363f * density, height - 122f * density)
                pump(1500)
                val done = capture(activity, "widgets-done")
                assertTrue("the page changed", difference(home, done, 0, height / 2) > 0.2f)
                assertEquals(
                    listOf("Clock", "Battery", "Calendar"),
                    storedLayout(activity).widgets.map { (_, widget) -> widget.kind.name },
                )
                val first = model.layout.value.pages[0].first().key
                tap(activity, 61f * density, 466f * density)
                pump(300)
                assertEquals(listOf(first), launched.map { it.key })
            }
        }
    }

    @Test
    fun `the calendar widget asks to read the calendar, then shows what is coming and opens it`() {
        seedSettings(
            Wallpaper.Procedural(ShaderWallpaper.Abyss),
            widgets = listOf(0 to HomeWidget("calendar", WidgetKind.Calendar, WidgetSize.Medium)),
        )
        val now = System.currentTimeMillis()
        val hour = 60 * 60 * 1000L
        FakeLucentApp.calendarAllowed = false
        FakeLucentApp.calendarEvents = listOf(
            CalendarEvent("Dentist", now + hour, now + 2 * hour, color = 0xFF3366FF.toInt()),
            CalendarEvent("Train to Lyon", now + 26 * hour, now + 28 * hour),
            CalendarEvent("Long gone", now - 3 * hour, now - 2 * hour),
        )
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    deliverFramesOnTheClock()
                    val density = activity.resources.displayMetrics.density
                    val model = ViewModelProvider(activity)[HomeViewModel::class.java]
                    val shadow = shadowOf(activity)
                    pump(1500)
                    awaitWallpaperMeasured(activity)
                    val band = (240 * density).toInt()
                    val asking = capture(activity, "calendar-asking")
                    assertFalse(model.agenda.value.allowed)
                    assertTrue("nothing is read before the user says so", model.agenda.value.events.isEmpty())

                    // A tap on the widget is where the system's question comes from.
                    tap(activity, 204f * density, 120f * density)
                    pump(600)
                    assertEquals(
                        listOf(Manifest.permission.READ_CALENDAR),
                        shadow.lastRequestedPermission.requestedPermissions.toList(),
                    )

                    // The user says yes: the week from now is read, what is over is not asked for.
                    FakeLucentApp.calendarAllowed = true
                    model.refreshAgenda()
                    pump(1200)
                    assertEquals(listOf("Dentist", "Train to Lyon"), model.agenda.value.events.map { it.title })
                    val showing = capture(activity, "calendar-events")
                    assertTrue("the events take the month's place", difference(asking, showing, 0, band) > 0.01f)

                    // From then on a tap opens the user's calendar on today.
                    shadow.clearNextStartedActivities()
                    tap(activity, 204f * density, 120f * density)
                    pump(600)
                    val opened = shadow.nextStartedActivity
                    assertEquals(Intent.ACTION_VIEW, opened.action)
                    assertEquals(CalendarContract.AUTHORITY, opened.data?.authority)
                    assertEquals("time", opened.data?.pathSegments?.first())
                }
            }
        } finally {
            FakeLucentApp.calendarAllowed = false
            FakeLucentApp.calendarEvents = emptyList()
        }
    }

    @Test
    fun `the weather follows the phone once asked to, and a town picked by name ends that`() {
        seedSettings(
            Wallpaper.Procedural(ShaderWallpaper.Abyss),
            widgets = listOf(0 to HomeWidget("weather", WidgetKind.Weather, WidgetSize.Medium)),
        )
        FakeLucentApp.weatherOnline = true
        FakeLucentApp.positionAllowed = false
        FakeLucentApp.position = WeatherPlace("Annecy", "Haute-Savoie, France", 45.9, 6.13)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    deliverFramesOnTheClock()
                    val density = activity.resources.displayMetrics.density
                    val model = ViewModelProvider(activity)[HomeViewModel::class.java]
                    val fetches = FakeLucentApp.weatherFetches.apply { clear() }
                    pump(1500)
                    awaitWallpaperMeasured(activity)

                    // The sheet that asks for a town also offers to follow the phone.
                    tap(activity, 204f * density, 120f * density)
                    pump(1500)
                    capture(activity, "position-sheet")
                    tap(activity, 87f * density, 104f * density)
                    pump(600)
                    assertEquals(
                        listOf(Manifest.permission.ACCESS_COARSE_LOCATION),
                        shadowOf(activity).lastRequestedPermission.requestedPermissions.toList(),
                    )
                    assertNull("nothing is looked up before the user says yes", model.settings.value!!.weatherPlace)

                    // The user says yes: the weather is asked for where the phone is.
                    val annecy = FakeLucentApp.position!!
                    FakeLucentApp.positionAllowed = true
                    model.followPosition()
                    pump(1200)
                    assertEquals(annecy, model.settings.value!!.weatherPlace)
                    assertTrue(model.settings.value!!.weatherByPosition)
                    assertEquals(PositionStatus.Following, model.position.value)
                    assertEquals(listOf(annecy), fetches.toList())
                    capture(activity, "position-following")

                    // A walk to the next quarter changes nothing; a trip to another town does.
                    FakeLucentApp.position = annecy.copy(latitude = 45.91, longitude = 6.14)
                    model.refreshPosition(force = true)
                    pump(900)
                    assertEquals(annecy, model.settings.value!!.weatherPlace)
                    val chambery = WeatherPlace("Chambéry", "Savoie, France", 45.57, 5.92)
                    FakeLucentApp.position = chambery
                    model.refreshPosition(force = true)
                    pump(900)
                    assertEquals(chambery, model.settings.value!!.weatherPlace)
                    assertEquals(chambery, fetches.last())

                    // When the phone cannot say where it is, that is said, and the town stays.
                    FakeLucentApp.position = null
                    model.refreshPosition(force = true)
                    pump(900)
                    assertEquals(PositionStatus.Failed, model.position.value)
                    assertEquals(chambery, model.settings.value!!.weatherPlace)

                    // A town picked by name is where the weather stays from then on.
                    FakeLucentApp.position = annecy
                    model.setWeatherPlace(FakeLucentApp.LYON)
                    model.refreshPosition(force = true)
                    pump(900)
                    assertFalse(model.settings.value!!.weatherByPosition)
                    assertEquals(PositionStatus.Off, model.position.value)
                    assertEquals(FakeLucentApp.LYON, model.settings.value!!.weatherPlace)
                }
            }
        } finally {
            FakeLucentApp.positionAllowed = false
            FakeLucentApp.position = null
        }
    }

    @Test
    fun `the weather widget asks for a town, then shows its weather and says when it is offline`() {
        seedSettings(
            Wallpaper.Procedural(ShaderWallpaper.Abyss),
            widgets = listOf(0 to HomeWidget("weather", WidgetKind.Weather, WidgetSize.Medium)),
        )
        FakeLucentApp.weatherOnline = true
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                deliverFramesOnTheClock()
                val density = activity.resources.displayMetrics.density
                val height = activity.window.decorView.height
                val model = ViewModelProvider(activity)[HomeViewModel::class.java]
                val fetches = FakeLucentApp.weatherFetches.apply { clear() }
                pump(1500)
                awaitWallpaperMeasured(activity)
                val unset = capture(activity, "weather-unset")
                assertNull("no town, nothing asked", model.weather.value.report)
                assertTrue(fetches.isEmpty())

                // A tap on the widget asks which town; typing a name lists the towns found.
                tap(activity, 204f * density, 120f * density)
                pump(1500)
                val sheet = capture(activity, "weather-sheet")
                assertTrue("the sheet opens", difference(unset, sheet, 0, height / 4) > 0.3f)
                type(activity, KeyEvent.KEYCODE_L, KeyEvent.KEYCODE_Y, KeyEvent.KEYCODE_O, KeyEvent.KEYCODE_N)
                // The pause before a search is asked runs on the real clock.
                repeat(12) {
                    Thread.sleep(60)
                    pump(40)
                }
                capture(activity, "weather-places")

                // The first town found is taken: it is remembered, and its weather fetched.
                tap(activity, 100f * density, 72f * density)
                repeat(6) {
                    Thread.sleep(60)
                    pump(300)
                }
                val shown = capture(activity, "weather-shown")
                assertEquals(FakeLucentApp.LYON, model.settings.value?.weatherPlace)
                assertEquals(listOf(FakeLucentApp.LYON), fetches.toList())
                assertEquals(4, model.weather.value.report?.temperature)
                assertTrue("the widget shows it", difference(unset, shown, 0, height / 4) > 0.01f)

                // A tap on the widget asks again; without a connection the last weather
                // stays, and is said to be old.
                tap(activity, 204f * density, 120f * density)
                pump(600)
                assertEquals(2, fetches.size)
                assertFalse(model.weather.value.failed)
                FakeLucentApp.weatherOnline = false
                try {
                    tap(activity, 204f * density, 120f * density)
                    pump(600)
                    assertEquals(3, fetches.size)
                    assertTrue(model.weather.value.failed)
                    assertEquals("the old weather is kept", 4, model.weather.value.report?.temperature)
                    capture(activity, "weather-offline")
                } finally {
                    FakeLucentApp.weatherOnline = true
                }
            }
        }
    }

    @Test
    fun `apps with notifications waiting carry their count, when the marks are turned on`() {
        seedSettings(Wallpaper.Procedural(ShaderWallpaper.Abyss), showBadges = true)
        Badges.publish(emptyMap())
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                deliverFramesOnTheClock()
                val density = activity.resources.displayMetrics.density
                val model = ViewModelProvider(activity)[HomeViewModel::class.java]
                val user = Process.myUserHandle().hashCode()
                pump(1500)

                // The corner of the first icon of the page, where its mark goes.
                fun marked(shot: Bitmap): Int {
                    var red = 0
                    for (x in (72 * density).toInt() until (104 * density).toInt() step 2) {
                        for (y in (10 * density).toInt() until (40 * density).toInt() step 2) {
                            val pixel = shot.getPixel(x, y)
                            if (Color.red(pixel) > 230 && Color.green(pixel) in 40..80 &&
                                Color.blue(pixel) in 30..70
                            ) {
                                red++
                            }
                        }
                    }
                    return red
                }
                assertEquals("nothing waiting, nothing drawn", 0, marked(capture(activity, "badges-none")))

                try {
                    Badges.publish(mapOf(Badges.key("fake.app4", user) to 3, Badges.key("fake.app1", user) to 120))
                    pump(600)
                    assertTrue("the first icon carries its count", marked(capture(activity, "badges")) > 40)

                    // Turned off in the settings, the marks go, whatever is waiting.
                    model.update { it.copy(showBadges = false) }
                    pump(600)
                    assertEquals(0, marked(capture(activity, "badges-off")))
                } finally {
                    Badges.publish(emptyMap())
                }
            }
        }
    }

    @Test
    fun `a widget of another app is offered in the picker and takes its place in a pane of glass`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val system = shadowOf(AppWidgetManager.getInstance(context))
        val notes = fakeWidget(context, "Notes", widthDp = 250, heightDp = 110)
        system.addInstalledProvidersForProfile(Process.myUserHandle(), notes)
        system.addInstalledProvider(notes)
        system.setAllowedToBindAppWidgets(true)
        seedSettings(Wallpaper.Procedural(ShaderWallpaper.Abyss))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                deliverFramesOnTheClock()
                val density = activity.resources.displayMetrics.density
                val height = activity.window.decorView.height
                val model = ViewModelProvider(activity)[HomeViewModel::class.java]
                pump(1500)
                longPress(activity, 109f * density, 420f * density)
                pump(1500)
                tap(activity, 139f * density, height - 122f * density)
                // The list of what other apps offer is read off the main thread.
                repeat(6) {
                    Thread.sleep(50)
                    pump(300)
                }
                val picker = capture(activity, "widgets-picker-apps")

                // "Notes", listed under what other apps offer. The system has already said the
                // widget may be shown, and it has no set-up screen: it lands on the page.
                tap(activity, 60f * density, 844f * density)
                pump(1500)
                val placed = model.layout.value.widgetsOn(0).single()
                assertEquals(WidgetKind.App, placed.kind)
                assertEquals("fake.widgets/fake.widgets.Notes", placed.provider)
                assertEquals("wider than half the page, two rows high", WidgetSize.Medium, placed.size)
                val shown = capture(activity, "widgets-app-placed")
                assertTrue("the picker left", difference(picker, shown, height / 2, height) > 0.3f)

                // It is stored like any other widget, with the number the system knows it by.
                tap(activity, 363f * density, height - 122f * density)
                pump(1500)
                val stored = storedLayout(activity).widgets.single().second
                assertEquals(placed, stored)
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
        const val FRAME_MILLIS = 16L
        const val SEED_ATTEMPTS = 5
        const val TAKEOVER_BUTTON_Y = 503f
        const val TAKEOVER_APPLY_Y = 840f
        const val TAKEOVER_CLOSE_Y = 840f
        const val STORE_ATTEMPTS = 60
        const val SEED_SETTLE_MILLIS = 60L
        const val BAND_BLUE = 0xFF1565C0.toInt()
        const val BAND_AMBER = 0xFFFFC107.toInt()
    }
}
