package app.lucent.launcher.wallpaper

/** Which wallpaper Lucent draws behind the home screen. */
sealed interface Wallpaper {
    /** Stable identifier stored in preferences. */
    val id: String

    data class Procedural(val shader: ShaderWallpaper) : Wallpaper {
        override val id: String get() = "$SHADER_PREFIX${shader.id}"
    }

    /**
     * An image the user picked, copied into app storage. [version] changes on every pick so
     * observers reload even though the file path stays the same.
     */
    data class Image(val version: Long) : Wallpaper {
        override val id: String get() = "$IMAGE_PREFIX$version"
    }

    companion object {
        private const val SHADER_PREFIX = "shader:"
        private const val IMAGE_PREFIX = "image:"

        val Default: Wallpaper = Procedural(ShaderWallpaper.Aurora)

        /** Tolerant parser: anything unknown falls back to [Default]. */
        fun fromId(id: String?): Wallpaper = when {
            id == null -> Default

            id.startsWith(SHADER_PREFIX) ->
                ShaderWallpaper.fromId(id.removePrefix(SHADER_PREFIX))?.let(::Procedural) ?: Default

            id.startsWith(IMAGE_PREFIX) ->
                id.removePrefix(IMAGE_PREFIX).toLongOrNull()?.let(::Image) ?: Default

            else -> Default
        }
    }
}
