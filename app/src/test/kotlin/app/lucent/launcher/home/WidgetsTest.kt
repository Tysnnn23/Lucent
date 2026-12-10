package app.lucent.launcher.home

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import java.time.DayOfWeek
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WidgetsTest {
    private val apps = testApps(30)
    private val items = apps.map { HomeItem.App(it) }
    private val shape = PageShape(columns = 4, rows = 6)

    private fun widget(id: String, size: WidgetSize, kind: WidgetKind = WidgetKind.Clock) = HomeWidget(id, kind, size)

    @Test
    fun `small widgets pair up, wide ones keep a line to themselves`() {
        val a = widget("a", WidgetSize.Small)
        val b = widget("b", WidgetSize.Small)
        val c = widget("c", WidgetSize.Small)
        val wide = widget("w", WidgetSize.Medium)

        assertEquals(listOf(WidgetLine(listOf(a, b), 2), WidgetLine(listOf(c), 2)), WidgetBand.lines(listOf(a, b, c)))
        assertEquals(
            "a small one waiting for a partner is not joined across a wide one",
            listOf(WidgetLine(listOf(a), 2), WidgetLine(listOf(wide), 2), WidgetLine(listOf(b), 2)),
            WidgetBand.lines(listOf(a, wide, b)),
        )
        assertEquals(2, WidgetBand.wantedRows(listOf(a, b)))
        assertEquals(4, WidgetBand.wantedRows(listOf(a, b, c)))
    }

    @Test
    fun `a band always leaves a row of icons`() {
        val large = widget("l", WidgetSize.Large)
        val huge = widget("x", WidgetSize.ExtraLarge)
        assertTrue(WidgetBand.fits(listOf(large), pageRows = 6))
        assertFalse("six rows of widget on six rows of page", WidgetBand.fits(listOf(huge), pageRows = 6))
        assertTrue(WidgetBand.fits(listOf(huge), pageRows = 7))
        assertEquals("squeezed rather than dropped when the grid got coarser", 4, WidgetBand.rows(listOf(huge), 5))
        assertEquals(0, WidgetBand.rows(emptyList(), 6))
    }

    @Test
    fun `adding a widget pushes the icons it displaces to the next page`() {
        val layout = HomeLayout(dock = emptyList(), pages = listOf(items.take(24), items.drop(24)))
        val added = layout.addWidget(0, widget("a", WidgetSize.Medium), shape)!!

        assertEquals(16, added.capacityOf(0, shape))
        assertEquals(items.take(16), added.pages[0])
        assertEquals(items.drop(16), added.pages[1])
        assertEquals(listOf(widget("a", WidgetSize.Medium)), added.widgetsOn(0))
        assertEquals("nothing is lost", items, added.items)
    }

    @Test
    fun `a page takes widgets until one row of icons is left, then refuses`() {
        val layout = HomeLayout(dock = emptyList(), pages = listOf(items.take(4)))
        val one = layout.addWidget(0, widget("a", WidgetSize.Large), shape)!!
        assertNull(
            "four rows taken, two more would leave none",
            one.addWidget(0, widget("b", WidgetSize.Medium), shape),
        )
        assertNull(one.resizeWidget("a", WidgetSize.ExtraLarge, shape))
        assertNull("no such page", layout.addWidget(5, widget("c", WidgetSize.Small), shape))

        val own = layout.addWidget(1, widget("d", WidgetSize.Small), shape)!!
        assertEquals("one past the last page starts a page for the widget", 2, own.pages.size)
        assertEquals(listOf(widget("d", WidgetSize.Small)), own.widgetsOn(1))
    }

    @Test
    fun `resizing and removing change what the page holds`() {
        val layout = HomeLayout(dock = emptyList(), pages = listOf(items.take(16)))
            .addWidget(0, widget("a", WidgetSize.Small), shape)!!
        assertEquals(items.take(16), layout.pages[0])

        val grown = layout.resizeWidget("a", WidgetSize.Large, shape)!!
        assertEquals(WidgetSize.Large, grown.findWidget("a")!!.second.size)
        assertEquals(items.take(8), grown.pages[0])
        assertEquals(items.subList(8, 16), grown.pages[1])

        val removed = grown.removeWidget("a")
        assertTrue(removed.bands.isEmpty())
        assertEquals("icons already moved on stay where they are", grown.pages, removed.pages)
        assertEquals(layout, layout.removeWidget("nobody"))
    }

    @Test
    fun `stacked widgets share one place, whatever their number`() {
        val alone = HomeLayout(dock = emptyList(), pages = listOf(items.take(16)))
            .addWidget(0, widget("a", WidgetSize.Small), shape)!!
            .addWidget(0, widget("b", WidgetSize.Medium, WidgetKind.Calendar), shape)!!
        val icons = alone.pages

        // The newcomer goes behind, at the size of the place it joins; no icon moves for it.
        val two = alone.stackWidget("a", widget("c", WidgetSize.Large, WidgetKind.Battery))!!
        val band = two.widgetsOn(0)
        assertEquals(listOf("a", "c", "b"), band.map { it.id })
        assertEquals(listOf(WidgetSize.Small, WidgetSize.Small, WidgetSize.Medium), band.map { it.size })
        assertEquals(listOf("a", "b"), WidgetBand.fronts(band).map { it.id })
        assertEquals(listOf("a", "c"), WidgetBand.stackOf(band, band[0]).map { it.id })
        assertEquals(listOf("a", "c"), WidgetBand.stackOf(band, band[1]).map { it.id })
        assertEquals(listOf("b"), WidgetBand.stackOf(band, band[2]).map { it.id })
        assertEquals(WidgetBand.lines(alone.widgetsOn(0)).map { it.rows }, WidgetBand.lines(band).map { it.rows })
        assertEquals(icons, two.pages)

        // Stacking on any widget of a stack adds to that stack, after its last one.
        val three = two.stackWidget("c", widget("d", WidgetSize.Small, WidgetKind.Weather))!!
        assertEquals(listOf("a", "c", "d", "b"), three.widgetsOn(0).map { it.id })
        assertEquals(1, three.widgetsOn(0).filter { it.id != "b" }.map { it.stack }.distinct().size)
        assertNull(alone.stackWidget("nobody", widget("x", WidgetSize.Small)))

        // A stack holds only so many.
        var full = alone
        repeat(WidgetBand.MAX_STACK - 1) { full = full.stackWidget("a", widget("n$it", WidgetSize.Small))!! }
        assertNull(full.stackWidget("a", widget("x", WidgetSize.Small)))
    }

    @Test
    fun `a stack changes size as one, and a stack of one is a widget on its own again`() {
        val layout = HomeLayout(dock = emptyList(), pages = listOf(items.take(16)))
            .addWidget(0, widget("a", WidgetSize.Small), shape)!!
            .stackWidget("a", widget("b", WidgetSize.Small, WidgetKind.Battery))!!
            .stackWidget("a", widget("c", WidgetSize.Small, WidgetKind.Calendar))!!

        val grown = layout.resizeWidget("b", WidgetSize.Large, shape)!!
        assertEquals(List(3) { WidgetSize.Large }, grown.widgetsOn(0).map { it.size })
        assertEquals("one place, four rows", 4, WidgetBand.rows(grown.widgetsOn(0), shape.rows))

        // Removing the one in front leaves the next in its place.
        val two = grown.removeWidget("a")
        assertEquals(listOf("b", "c"), two.widgetsOn(0).map { it.id })
        assertTrue(two.widgetsOn(0).all { it.stack.isNotEmpty() })
        assertEquals(listOf("b"), WidgetBand.fronts(two.widgetsOn(0)).map { it.id })

        val one = two.removeWidget("c")
        assertEquals(listOf(widget("b", WidgetSize.Large, WidgetKind.Battery)), one.widgetsOn(0))
    }

    @Test
    fun `stacks survive being stored`() {
        val theirs = HomeWidget("w", WidgetKind.App, WidgetSize.Small, appWidgetId = 42, provider = "pkg/pkg.Notes")
        val layout = HomeLayout(dock = emptyList(), pages = listOf(items.take(4)))
            .addWidget(0, widget("a", WidgetSize.Small), shape)!!
            .stackWidget("a", theirs)!!
            .stackWidget("a", widget("c", WidgetSize.Small, WidgetKind.Weather))!!
            .addWidget(0, widget("d", WidgetSize.Small, WidgetKind.Battery), shape)!!
        val text = LayoutCodec.encode(layout.toStored())
        assertEquals(layout, reconcile(LayoutCodec.decode(text)!!, apps.take(4)))
        assertTrue("a widget on its own is written as before", text.contains("widget\t0\td\tBattery\tSmall\n"))

        // The stack is the last field; a line without it is a widget on its own.
        val old = LayoutCodec.decode(
            "lucent-layout\t1\ndock\npage\napp\tk\nwidget\t0\tw\tApp\tSmall\t42\tpkg/pkg.Notes\n",
        )!!
        assertEquals(listOf(0 to theirs), old.widgets)
    }

    @Test
    fun `every place of a band stands where its line puts it`() {
        val band = listOf(
            widget("a", WidgetSize.Small),
            widget("b", WidgetSize.Small),
            widget("c", WidgetSize.Medium),
            widget("d", WidgetSize.Small),
        )
        assertEquals(
            listOf(
                WidgetSlot(band[0], column = 0, columns = 1, row = 0, rows = 2),
                WidgetSlot(band[1], column = 1, columns = 1, row = 0, rows = 2),
                WidgetSlot(band[2], column = 0, columns = 2, row = 2, rows = 2),
                WidgetSlot(band[3], column = 0, columns = 1, row = 4, rows = 2),
            ),
            WidgetBand.slots(band),
        )
        // On a screen: a band 400 wide and 600 high from x = 10, each pane inset by 5.
        val places = BandGeometry(left = 10f, width = 400f, height = 600f, rows = 6, gap = 5f)
        val slots = WidgetBand.slots(band)
        assertEquals(Rect(215f, 5f, 405f, 195f), places.rect(slots[1]))
        assertEquals(Rect(15f, 205f, 405f, 395f), places.rect(slots[2]))
        // A pane is picked up by its middle; its corners belong to its marks.
        assertEquals(band[2], places.slotAt(slots, Offset(200f, 300f), marks = 30f)?.front)
        assertNull("the remove mark", places.slotAt(slots, Offset(20f, 210f), marks = 30f))
        assertNull("the stack mark", places.slotAt(slots, Offset(400f, 210f), marks = 30f))
        assertNull("the resize corner", places.slotAt(slots, Offset(400f, 390f), marks = 30f))
        assertEquals(
            "the fourth corner has no mark",
            band[2],
            places.slotAt(slots, Offset(20f, 390f), marks = 30f)?.front,
        )
        assertNull("between two panes", places.slotAt(slots, Offset(210f, 100f), marks = 30f))
    }

    @Test
    fun `a widget held over the band goes before the place it is before, reading like a page`() {
        val a = widget("a", WidgetSize.Small)
        val b = widget("b", WidgetSize.Small)
        val c = widget("c", WidgetSize.Medium)
        // "a" is in the air: the others are "b", on the right of the first line, and "c" below.
        val others = WidgetBand.slots(listOf(a, b, c)).filter { it.front.id != "a" }
        assertEquals("left of b", 0, WidgetBand.insertionIndex(others, x = 0.5f, y = 1f))
        assertEquals("past the middle of b", 1, WidgetBand.insertionIndex(others, x = 1.6f, y = 1f))
        assertEquals("left half of c", 1, WidgetBand.insertionIndex(others, x = 0.5f, y = 3f))
        assertEquals("right half of c", 2, WidgetBand.insertionIndex(others, x = 1.5f, y = 3f))
        assertEquals("below everything", 2, WidgetBand.insertionIndex(others, x = 0.2f, y = 9f))
        assertEquals("an empty band", 0, WidgetBand.insertionIndex(emptyList(), x = 1f, y = 1f))
    }

    @Test
    fun `a widget is moved within its page and to another, its stack with it`() {
        val layout = HomeLayout(dock = emptyList(), pages = listOf(items.take(8), items.subList(8, 28)))
            .addWidget(0, widget("a", WidgetSize.Small), shape)!!
            .addWidget(0, widget("b", WidgetSize.Small, WidgetKind.Battery), shape)!!
            .addWidget(0, widget("c", WidgetSize.Medium, WidgetKind.Calendar), shape)!!
            .stackWidget("a", widget("a2", WidgetSize.Small, WidgetKind.Weather))!!

        // After "b": the two small ones swap, and the stack stays whole.
        val swapped = layout.moveWidget("a", 0, 1, shape)!!
        assertEquals(listOf("b", "a", "a2", "c"), swapped.widgetsOn(0).map { it.id })
        assertEquals(layout.pages, swapped.pages)
        assertEquals("where it already is", layout, layout.moveWidget("a", 0, 0, shape))
        // Past the last place it goes last, where the page has the rows for one more line.
        val tall = PageShape(columns = 4, rows = 8)
        assertEquals(listOf("b", "c", "a", "a2"), layout.moveWidget("a", 0, 9, tall)!!.widgetsOn(0).map { it.id })
        assertNull("a line too many for this page", layout.moveWidget("a", 0, 9, shape))

        // To the next page: it leaves the first, and the icons it displaces there move on.
        val away = layout.moveWidget("a", 1, 0, shape)!!
        assertEquals(listOf("b", "c"), away.widgetsOn(0).map { it.id })
        assertEquals(listOf("a", "a2"), away.widgetsOn(1).map { it.id })
        assertEquals(items.take(8), away.pages[0])
        assertEquals("two rows of icons made room", items.subList(8, 24), away.pages[1])
        assertEquals(items.subList(24, 28), away.pages[2])

        // One page past the last starts a page; a page that is full takes nothing more.
        val fresh = layout.moveWidget("c", 2, 0, shape)!!
        assertEquals(listOf("c"), fresh.widgetsOn(2).map { it.id })
        assertEquals(3, fresh.pages.size)
        val full = layout.addWidget(1, widget("x", WidgetSize.Large), shape)!!
        assertNull(full.moveWidget("c", 1, 0, shape))
        assertNull(layout.moveWidget("nobody", 0, 0, shape))
        assertNull(layout.moveWidget("a", 5, 0, shape))

        // The last widget to leave a page takes its band with it.
        val one = HomeLayout(dock = emptyList(), pages = listOf(items.take(4), items.subList(4, 8)))
            .addWidget(0, widget("a", WidgetSize.Small), shape)!!
        val gone = one.moveWidget("a", 1, 0, shape)!!
        assertTrue(gone.widgetsOn(0).isEmpty())
        assertFalse(0 in gone.bands)
    }

    @Test
    fun `a page with only widgets is not an empty page, and widgets follow their page`() {
        val layout = HomeLayout(
            dock = emptyList(),
            pages = listOf(items.take(2), emptyList(), emptyList(), items.drop(28)),
            bands = mapOf(2 to listOf(widget("a", WidgetSize.Medium)), 3 to listOf(widget("b", WidgetSize.Small))),
        )
        val tidy = layout.withoutEmptyPages()
        assertEquals(listOf(items.take(2), emptyList(), items.drop(28)), tidy.pages)
        assertEquals(listOf(widget("a", WidgetSize.Medium)), tidy.widgetsOn(1))
        assertEquals(listOf(widget("b", WidgetSize.Small)), tidy.widgetsOn(2))
    }

    @Test
    fun `widgets survive being stored, and what is not a widget is skipped`() {
        val layout = HomeLayout(
            dock = items.take(2),
            pages = listOf(items.subList(2, 6), items.subList(6, 8)),
            bands = mapOf(
                0 to listOf(widget("a", WidgetSize.Small), widget("b", WidgetSize.Small, WidgetKind.Battery)),
                1 to listOf(widget("c", WidgetSize.Large, WidgetKind.Calendar)),
            ),
        )
        val stored = LayoutCodec.decode(LayoutCodec.encode(layout.toStored()))!!
        assertEquals(layout, reconcile(stored, apps.take(8)))

        val odd = LayoutCodec.decode(
            "lucent-layout\t1\ndock\npage\napp\tk\n" +
                "widget\t0\tw1\tClock\tSmall\n" +
                "widget\t0\tw2\tHologram\tSmall\n" +
                "widget\tzero\tw3\tClock\tSmall\n" +
                "widget\t0\tw4\tClock\tGiant\n",
        )!!
        assertEquals(listOf(0 to widget("w1", WidgetSize.Small)), odd.widgets)
    }

    @Test
    fun `another app's widget is stored with the number the system knows it by`() {
        val theirs = HomeWidget("w", WidgetKind.App, WidgetSize.Medium, appWidgetId = 42, provider = "pkg/pkg.Notes")
        val layout = HomeLayout(dock = emptyList(), pages = listOf(items.take(4)), bands = mapOf(0 to listOf(theirs)))
        val text = LayoutCodec.encode(layout.toStored())
        assertEquals(layout, reconcile(LayoutCodec.decode(text)!!, apps.take(4)))

        val numberless = LayoutCodec.decode("lucent-layout\t1\ndock\npage\napp\tk\nwidget\t0\tw\tApp\tSmall\n")!!
        assertTrue("without its number it could not be shown: left out", numberless.widgets.isEmpty())
    }

    @Test
    fun `a widget is given the smallest size it fits in, or a smaller one when the page is short of room`() {
        fun fitting(width: Int, height: Int) = WidgetSize.fitting(width, height, pageWidthDp = 400f, rowHeightDp = 100f)
        assertEquals(WidgetSize.Small, fitting(110, 110))
        assertEquals(WidgetSize.Medium, fitting(250, 110))
        assertEquals(WidgetSize.Large, fitting(250, 260))
        assertEquals("tall and narrow has no size of its own", WidgetSize.Large, fitting(110, 260))
        assertEquals(WidgetSize.ExtraLarge, fitting(250, 480))

        val taken = listOf(widget("a", WidgetSize.Medium))
        assertEquals(WidgetSize.Large, WidgetBand.sizeFor(emptyList(), WidgetSize.Large, pageRows = 6))
        assertEquals(
            "four rows no longer fit, two do",
            WidgetSize.Medium,
            WidgetBand.sizeFor(taken, WidgetSize.Large, 6),
        )
        assertEquals(WidgetSize.Large, WidgetBand.sizeFor(emptyList(), WidgetSize.ExtraLarge, 6))
        assertNull(WidgetBand.sizeFor(taken + widget("b", WidgetSize.Medium), WidgetSize.Small, 6))
    }

    @Test
    fun `the icons of a page start below its widgets`() {
        val grid = GridGeometry(
            top = 100f,
            width = 400f,
            height = 600f,
            sidePadding = 0f,
            columns = 4,
            rows = 6,
            iconSize = 60f,
            contentHeight = 80f,
        )
        val below = grid.below(2)
        assertEquals(4, below.rows)
        assertEquals(grid.cellHeight, below.cellHeight, 0.001f)
        assertEquals("the first cell of the page is where the third row was", grid.cellOrigin(8), below.cellOrigin(0))
        assertEquals(grid.iconCenter(11), below.iconCenter(3))
        assertNull("the widgets are not a cell", below.cellAt(grid.iconCenter(4)))
        assertEquals(0, below.cellAt(grid.iconCenter(8)))
        assertEquals("a row of icons is always left", 1, grid.below(9).rows)
        assertTrue(grid.below(0) === grid)
    }

    @Test
    fun `the hands of the clock`() {
        val three = WidgetMath.hands(3, 0, 0)
        assertEquals(90f, three.hour, 0.001f)
        assertEquals(0f, three.minute, 0.001f)

        val halfPast = WidgetMath.hands(18, 30, 30)
        assertEquals("the hour hand is halfway to seven", 195f, halfPast.hour, 0.001f)
        assertEquals(183f, halfPast.minute, 0.001f)
        assertEquals(180f, halfPast.second, 0.001f)
        assertEquals(0f, WidgetMath.hands(12, 0, 0).hour, 0.001f)
    }

    @Test
    fun `a month laid out in weeks`() {
        // December 2026 starts on a Tuesday and has 31 days.
        val december = LocalDate.of(2026, 12, 9)
        val monday = WidgetMath.monthGrid(december, DayOfWeek.MONDAY)
        assertEquals(listOf(null, 1, 2, 3, 4, 5, 6), monday[0])
        assertEquals(listOf(28, 29, 30, 31, null, null, null), monday.last())
        assertTrue(monday.all { it.size == 7 })

        val sunday = WidgetMath.monthGrid(december, DayOfWeek.SUNDAY)
        assertEquals(listOf(null, null, 1, 2, 3, 4, 5), sunday[0])
        assertEquals((1..31).toList(), sunday.flatten().filterNotNull())

        // February 2026 starts on a Sunday: with weeks starting on Sunday it fills four rows exactly.
        assertEquals(4, WidgetMath.monthGrid(LocalDate.of(2026, 2, 14), DayOfWeek.SUNDAY).size)
        assertEquals(DayOfWeek.SATURDAY, WidgetMath.weekDays(DayOfWeek.SUNDAY).last())
        assertEquals(DayOfWeek.MONDAY, WidgetMath.weekDays(DayOfWeek.MONDAY).first())
    }

    @Test
    fun `battery level in percent, or nothing when the system does not say`() {
        assertEquals(50, WidgetMath.batteryPercent(50, 100))
        assertEquals(37, WidgetMath.batteryPercent(75, 200))
        assertEquals(100, WidgetMath.batteryPercent(120, 100))
        assertNull(WidgetMath.batteryPercent(-1, 100))
        assertNull(WidgetMath.batteryPercent(50, 0))
    }
}
