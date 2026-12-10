package app.lucent.launcher.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PositionTest {
    private fun at(latitude: Double, longitude: Double) = WeatherPlace("here", "", latitude, longitude)

    @Test
    fun `coordinates are sent to about a kilometre, no finer`() {
        assertEquals(45.75, Position.coarse(45.74906), 0.0)
        assertEquals(4.85, Position.coarse(4.84789), 0.0)
        assertEquals(-90.54, Position.coarse(-90.54204), 0.0)
        // Two streets of the same quarter are the same place, as far as the weather goes.
        assertEquals(Position.coarse(48.85661), Position.coarse(48.85912), 0.0)
    }

    @Test
    fun `distances are those of the globe`() {
        // Paris to Lyon, as the crow flies.
        assertEquals(392.0, Position.kilometres(48.8566, 2.3522, 45.7640, 4.8357), 3.0)
        assertEquals(0.0, Position.kilometres(10.0, 20.0, 10.0, 20.0), 1e-9)
        // A degree of longitude is shorter the further from the equator.
        assertEquals(111.2, Position.kilometres(0.0, 0.0, 0.0, 1.0), 0.5)
        assertEquals(55.6, Position.kilometres(60.0, 0.0, 60.0, 1.0), 0.5)
    }

    @Test
    fun `the weather moves only when the phone has gone far enough`() {
        val home = at(45.75, 4.85)
        assertTrue("nowhere yet", Position.moved(null, home))
        assertFalse("the next quarter", Position.moved(home, at(45.77, 4.86)))
        assertTrue("the next town", Position.moved(home, at(45.75, 4.95)))
    }
}
