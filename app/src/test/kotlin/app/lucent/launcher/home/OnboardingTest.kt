package app.lucent.launcher.home

import android.content.Context
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import app.lucent.launcher.system.DeviceCare
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OnboardingTest {
    @Test
    fun `the setup goes forward and back one step at a time and stops at its ends`() {
        val steps = OnboardingStep.entries
        assertEquals(OnboardingStep.Welcome, steps.first())
        assertEquals(OnboardingStep.Ready, steps.last())
        assertTrue(steps.first().isFirst)
        assertTrue(steps.last().isLast)
        assertEquals(steps.first(), steps.first().previous())
        assertEquals(steps.last(), steps.last().next())

        var step = steps.first()
        val walked = generateSequence(step) { if (it.isLast) null else it.next() }.toList()
        assertEquals("every step is passed through, in order", steps.toList(), walked)
        step = steps.last()
        assertEquals(steps.reversed(), generateSequence(step) { if (it.isFirst) null else it.previous() }.toList())
    }

    @Test
    fun `phones that stop apps are told apart by who made them`() {
        assertTrue(DeviceCare.isMagicOs("HONOR"))
        assertTrue(DeviceCare.isMagicOs("Huawei"))
        assertFalse(DeviceCare.isMagicOs("Google"))
    }

    @Test
    fun `every list of settings pages ends on one any phone has`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val startup = DeviceCare.startupIntents(context)
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, startup.last().action)
        assertEquals("package:${context.packageName}", startup.last().dataString)
        assertTrue("the vendor's pages come first", startup.dropLast(1).all { it.component != null })
        val battery = DeviceCare.batteryIntents(context)
        assertEquals(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS, battery.first().action)
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, battery.last().action)
        assertFalse("nothing has been allowed yet", DeviceCare.isBatteryUnrestricted(context))
    }
}
