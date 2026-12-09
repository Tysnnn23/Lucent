package app.lucent.launcher.wallpaper

import org.junit.Assert.assertEquals
import org.junit.Test

class WallpaperTest {
    @Test
    fun `every wallpaper survives a round trip through its id`() {
        val all = ShaderWallpaper.entries.map { Wallpaper.Procedural(it) } + Wallpaper.Image(1_733_000_000_000)
        for (wallpaper in all) {
            assertEquals(wallpaper, Wallpaper.fromId(wallpaper.id))
        }
    }

    @Test
    fun `unknown or damaged ids fall back to the default`() {
        val broken = listOf(null, "", "shader:", "shader:nope", "image:", "image:abc", "something-else")
        for (id in broken) {
            assertEquals("id=$id", Wallpaper.Default, Wallpaper.fromId(id))
        }
    }

    @Test
    fun `shader ids are unique`() {
        assertEquals(ShaderWallpaper.entries.size, ShaderWallpaper.entries.map { it.id }.toSet().size)
    }
}
