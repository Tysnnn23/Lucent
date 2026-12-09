package app.lucent.launcher.icons

import android.util.Xml
import java.io.StringReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class IconPackTest {
    private fun parse(xml: String) = AppFilter.parse(Xml.newPullParser().apply { setInput(StringReader(xml)) })

    @Test
    fun `a pack's list is read, and what is not an app is skipped`() {
        val entries = parse(
            """
            <?xml version="1.0" encoding="utf-8"?>
            <resources>
                <iconback img1="back" />
                <scale factor="0.8" />
                <item component="ComponentInfo{com.example.mail/com.example.mail.Main}" drawable="mail" />
                <item component="ComponentInfo{com.example.maps/.MapsActivity}" drawable="maps" />
                <item component=":CALENDAR" drawable="calendar" />
                <item component="ComponentInfo{com.example.mail/com.example.mail.Main}" drawable="mail_alt" />
                <item component="ComponentInfo{com.example.broken}" drawable="broken" />
                <item component="ComponentInfo{com.example.empty/com.example.empty.Main}" drawable="" />
                <calendar component="ComponentInfo{com.example.cal/com.example.cal.Main}" prefix="cal_" />
            </resources>
            """.trimIndent(),
        )
        assertEquals(
            mapOf(
                // The first entry for an app wins.
                "com.example.mail/com.example.mail.Main" to "mail",
                "com.example.maps/com.example.maps.MapsActivity" to "maps",
            ),
            entries,
        )
    }

    @Test
    fun `components are matched in the form apps are known by`() {
        assertEquals("a.b/a.b.Main", AppFilter.componentKey("ComponentInfo{a.b/a.b.Main}"))
        assertEquals("a.b/a.b.Main", AppFilter.componentKey("ComponentInfo{a.b/.Main}"))
        assertEquals("a.b/c.d.Main", AppFilter.componentKey("ComponentInfo{a.b/c.d.Main}"))
        assertNull(AppFilter.componentKey("a.b/a.b.Main"))
        assertNull(AppFilter.componentKey("ComponentInfo{a.b/a.b.Main"))
        assertNull(AppFilter.componentKey(":BROWSER"))
    }
}
