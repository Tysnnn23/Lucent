package app.lucent.launcher.wallpaper

import androidx.annotation.StringRes
import app.lucent.launcher.R

/**
 * Original procedural wallpapers. Each is a single cheap fragment shader (a handful of sines,
 * no loops, no textures) so it can also animate on mid-range GPUs.
 *
 * Contract: `uniform float2 iResolution` (pixels), `uniform float iTime` (seconds).
 */
enum class ShaderWallpaper(val id: String, @StringRes val nameRes: Int, val source: String) {
    Aurora("aurora", R.string.wallpaper_aurora, AURORA),
    Dune("dune", R.string.wallpaper_dune, DUNE),
    Abyss("abyss", R.string.wallpaper_abyss, ABYSS),
    ;

    companion object {
        fun fromId(id: String): ShaderWallpaper? = entries.firstOrNull { it.id == id }
    }
}

// Shared helpers: screen-space dither hides banding in smooth gradients on OLED panels.
private const val COMMON = """
uniform float2 iResolution;
uniform float iTime;

float hash21(float2 p) {
    float3 p3 = fract(float3(p.x, p.y, p.x) * 0.1031);
    p3 += dot(p3, float3(p3.y, p3.z, p3.x) + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float3 dither(float3 color, float2 fragCoord) {
    return color + (hash21(fragCoord) - 0.5) / 255.0;
}
"""

/** Ribbons of teal, violet and rose drifting over deep indigo. */
private const val AURORA = COMMON + """
half4 main(float2 fragCoord) {
    float2 uv = fragCoord / iResolution;
    float2 p = float2(uv.x * iResolution.x / iResolution.y, uv.y);
    float t = iTime * 0.08;

    float2 q = p;
    q.x += 0.35 * sin(p.y * 2.3 + t * 2.0) + 0.15 * sin(p.y * 5.1 - t * 3.0);
    q.y += 0.25 * sin(p.x * 3.1 - t * 1.5);

    float bandA = 0.5 + 0.5 * sin(q.x * 3.2 + q.y * 1.4 + t);
    float bandB = 0.5 + 0.5 * sin(q.x * 1.7 - q.y * 2.6 - t * 1.3 + 1.7);

    float3 indigo = float3(0.04, 0.06, 0.20);
    float3 teal = float3(0.08, 0.60, 0.70);
    float3 violet = float3(0.58, 0.28, 0.86);
    float3 rose = float3(0.98, 0.52, 0.62);

    float3 color = mix(indigo, teal, smoothstep(0.15, 0.85, bandA));
    color = mix(color, violet, smoothstep(0.35, 0.95, bandB) * 0.75);
    color = mix(color, rose, smoothstep(0.55, 1.0, bandA * bandB) * 0.85);
    color *= mix(1.05, 0.72, uv.y * uv.y);

    return half4(dither(color, fragCoord), 1.0);
}
"""

/** Warm layered ridges: amber light over rose and plum shadows. */
private const val DUNE = COMMON + """
float ridge(float2 uv, float height, float freq, float phase, float amp) {
    float line = height + amp * sin(uv.x * freq + phase) + amp * 0.4 * sin(uv.x * freq * 2.3 - phase * 1.7);
    return smoothstep(line - 0.004, line + 0.16, uv.y);
}

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / iResolution;
    float t = iTime * 0.06;

    float3 sky = mix(float3(0.99, 0.80, 0.55), float3(0.96, 0.56, 0.42), smoothstep(0.0, 0.55, uv.y));
    float3 sand1 = float3(0.90, 0.45, 0.38);
    float3 sand2 = float3(0.66, 0.27, 0.36);
    float3 sand3 = float3(0.36, 0.14, 0.30);
    float3 sand4 = float3(0.16, 0.07, 0.19);

    float3 color = sky;
    color = mix(color, sand1, ridge(uv, 0.30, 3.1, t, 0.045));
    color = mix(color, sand2, ridge(uv, 0.47, 2.2, 1.9 - t * 0.8, 0.055));
    color = mix(color, sand3, ridge(uv, 0.64, 2.9, 4.2 + t * 0.6, 0.050));
    color = mix(color, sand4, ridge(uv, 0.82, 1.8, 0.7 - t * 0.5, 0.040));

    float sun = 1.0 - smoothstep(0.0, 0.42, distance(uv, float2(0.72, 0.16)));
    color += float3(0.20, 0.13, 0.05) * sun;

    return half4(dither(color, fragCoord), 1.0);
}
"""

/** Near-black depths with slow luminous blooms: easy on OLED power. */
private const val ABYSS = COMMON + """
float bloom(float2 p, float2 center, float radius) {
    float d = distance(p, center) / radius;
    return exp(-d * d);
}

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / iResolution;
    float2 p = float2(uv.x * iResolution.x / iResolution.y, uv.y);
    float aspect = iResolution.x / iResolution.y;
    float t = iTime * 0.07;

    float2 c1 = float2(aspect * (0.25 + 0.10 * sin(t * 1.3)), 0.30 + 0.06 * cos(t * 1.1));
    float2 c2 = float2(aspect * (0.80 + 0.08 * cos(t * 0.9)), 0.55 + 0.08 * sin(t * 1.4 + 1.0));
    float2 c3 = float2(aspect * (0.40 + 0.12 * sin(t * 0.7 + 2.0)), 0.85 + 0.05 * cos(t * 1.2));

    float3 color = float3(0.010, 0.014, 0.035);
    color += float3(0.05, 0.22, 0.55) * bloom(p, c1, 0.34);
    color += float3(0.34, 0.10, 0.52) * bloom(p, c2, 0.30);
    color += float3(0.02, 0.36, 0.38) * bloom(p, c3, 0.36);
    color = color / (1.0 + color * 0.6);

    return half4(dither(color, fragCoord), 1.0);
}
"""
