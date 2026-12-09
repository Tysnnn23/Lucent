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
    Prism("prism", R.string.wallpaper_prism, PRISM),
    Lagoon("lagoon", R.string.wallpaper_lagoon, LAGOON),
    Ember("ember", R.string.wallpaper_ember, EMBER),
    Petal("petal", R.string.wallpaper_petal, PETAL),
    Silk("silk", R.string.wallpaper_silk, SILK),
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

// Clamped as well: a colour brighter than white is not a colour the screen can be handed.
float3 dither(float3 color, float2 fragCoord) {
    return clamp(color + (hash21(fragCoord) - 0.5) / 255.0, 0.0, 1.0);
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

/** Light: pearl white crossed by pastel bands, as if seen through the edge of thick glass. */
private const val PRISM = COMMON + """
half4 main(float2 fragCoord) {
    float2 uv = fragCoord / iResolution;
    float2 p = float2(uv.x * iResolution.x / iResolution.y, uv.y);
    float t = iTime * 0.05;

    // One diagonal coordinate, bent the way a thick pane bends what lies behind it.
    float d = p.x * 1.7 + p.y * 0.95 + 0.14 * sin(p.y * 3.4 + t * 2.0) + 0.07 * sin(p.x * 9.0 - t);

    float3 pearl = float3(0.965, 0.965, 0.985);
    float3 sky = float3(0.60, 0.79, 1.00);
    float3 lilac = float3(0.80, 0.70, 1.00);
    float3 peach = float3(1.00, 0.78, 0.70);
    float3 mint = float3(0.70, 0.95, 0.87);

    float a = 0.5 + 0.5 * sin(d * 6.6 + t);
    float b = 0.5 + 0.5 * sin(d * 4.1 + 2.1 - t * 0.7);
    float c = 0.5 + 0.5 * sin(d * 10.0 + 4.0 + t * 0.5);

    float3 color = mix(pearl, sky, smoothstep(0.30, 1.0, a) * 0.80);
    color = mix(color, lilac, smoothstep(0.40, 1.0, b) * 0.70);
    color = mix(color, peach, smoothstep(0.35, 0.9, a * (1.0 - b)) * 0.90);
    color = mix(color, mint, smoothstep(0.70, 1.0, c) * 0.35);

    // A thin bright line where each band turns: the glint along an edge.
    float glint = smoothstep(0.985, 1.0, abs(sin(d * 3.3 + t * 0.5)));
    color += 0.05 * glint;
    color *= mix(1.0, 0.94, uv.y);

    return half4(dither(color, fragCoord), 1.0);
}
"""

/** Shallow water seen from above: turquoise falling away to deep blue, with light playing on the bottom. */
private const val LAGOON = COMMON + """
float caustic(float2 p, float t) {
    float2 q = p + 0.18 * float2(sin(p.y * 4.1 + t), cos(p.x * 3.7 - t * 1.2));
    float a = sin(q.x * 9.0 + sin(q.y * 5.0 + t));
    float b = sin(q.y * 8.0 - sin(q.x * 6.0 - t * 0.8));
    float line = 1.0 - abs(a + b) * 0.5;
    return line * line * line * line;
}

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / iResolution;
    float2 p = float2(uv.x * iResolution.x / iResolution.y, uv.y);
    float t = iTime * 0.10;

    float depth = smoothstep(0.0, 1.0, uv.y * 0.95 + 0.10 * sin(p.x * 2.2 + t) - 0.05);
    float3 shallow = float3(0.36, 0.88, 0.80);
    float3 middle = float3(0.05, 0.52, 0.72);
    float3 deep = float3(0.02, 0.13, 0.34);
    float3 color = mix(shallow, middle, smoothstep(0.0, 0.55, depth));
    color = mix(color, deep, smoothstep(0.45, 1.0, depth));

    // The light net fades as the water deepens.
    float net = caustic(p * 1.15, t) * (1.0 - depth * 0.85);
    color += float3(0.42, 0.50, 0.40) * net * 0.55;

    return half4(dither(color, fragCoord), 1.0);
}
"""

/** Dark: slow folds glowing orange and magenta over charcoal. Mostly black, so kind to an OLED panel. */
private const val EMBER = COMMON + """
half4 main(float2 fragCoord) {
    float2 uv = fragCoord / iResolution;
    float2 p = float2(uv.x * iResolution.x / iResolution.y, uv.y);
    float t = iTime * 0.07;

    float2 q = p;
    q.y += 0.11 * sin(p.x * 7.0 + t * 1.5) + 0.05 * sin(p.x * 15.0 - t * 2.0 + p.y * 4.0);
    q.x += 0.15 * sin(p.y * 3.0 + t);

    float fold = 0.5 + 0.5 * sin(q.y * 11.0 + q.x * 3.0 + t);
    float glow = fold * fold * fold;
    float veil = 0.5 + 0.5 * sin(q.y * 6.0 - q.x * 6.5 - t * 0.8 + 1.0);

    // The heat gathers low on the screen and thins out towards the top.
    float heat = smoothstep(0.0, 0.9, uv.y) * 0.75 + 0.25;

    float3 color = float3(0.030, 0.026, 0.040);
    color += float3(0.95, 0.30, 0.08) * glow * heat * 0.80;
    color += float3(0.62, 0.06, 0.36) * veil * veil * (1.0 - glow) * heat * 0.75;
    // The hottest part of each fold, written as products: a power of zero is undefined.
    float core = glow * glow;
    color += float3(1.00, 0.70, 0.28) * core * core * heat * 0.50;
    color = color / (1.0 + color * 0.55);

    return half4(dither(color, fragCoord), 1.0);
}
"""

/** Light and warm: large soft petals of coral, rose and gold over cream. */
private const val PETAL = COMMON + """
// A soft oval: [stretch] lengthens it along the direction [angle].
float petal(float2 p, float2 center, float radius, float stretch, float angle) {
    float2 d = p - center;
    float co = cos(angle);
    float si = sin(angle);
    float2 r = float2(d.x * co + d.y * si, (d.y * co - d.x * si) * stretch);
    float v = length(r) / radius;
    return exp(-v * v * 1.6);
}

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / iResolution;
    float aspect = iResolution.x / iResolution.y;
    float2 p = float2(uv.x * aspect, uv.y);
    float t = iTime * 0.06;

    float3 color = float3(0.995, 0.955, 0.905);
    float3 coral = float3(1.00, 0.52, 0.42);
    float3 rose = float3(0.98, 0.56, 0.72);
    float3 gold = float3(1.00, 0.80, 0.42);
    float3 plum = float3(0.62, 0.34, 0.66);

    float2 c1 = float2(aspect * 0.10, 0.22 + 0.03 * sin(t * 1.2));
    float2 c2 = float2(aspect * 0.95, 0.42 + 0.03 * cos(t));
    float2 c3 = float2(aspect * 0.30, 0.72 + 0.03 * sin(t * 0.8 + 1.0));
    float2 c4 = float2(aspect * 0.85, 0.98);

    color = mix(color, gold, petal(p, c1, 0.34, 1.7, 0.7 + 0.1 * sin(t)) * 0.85);
    color = mix(color, rose, petal(p, c2, 0.36, 1.9, -0.6 + 0.1 * cos(t * 0.9)) * 0.85);
    color = mix(color, coral, petal(p, c3, 0.38, 1.8, 0.5 + 0.1 * sin(t * 0.7)) * 0.90);
    color = mix(color, plum, petal(p, c4, 0.40, 1.6, -0.4) * 0.80);

    return half4(dither(color, fragCoord), 1.0);
}
"""

/** Graphite cloth catching the light in long folds. No colour of its own: made for tinted icons. */
private const val SILK = COMMON + """
half4 main(float2 fragCoord) {
    float2 uv = fragCoord / iResolution;
    float2 p = float2(uv.x * iResolution.x / iResolution.y, uv.y);
    float t = iTime * 0.06;

    float w = p.x * 2.6 + 0.55 * sin(p.y * 2.6 + t) + 0.22 * sin(p.y * 5.6 - p.x * 3.0 + t * 1.3);
    float sheen = 0.5 + 0.5 * sin(w * 6.4);
    float fine = 0.5 + 0.5 * sin(w * 12.8 + 1.0);

    float light = 0.055 + 0.30 * sheen * sheen + 0.07 * fine * sheen;
    light *= mix(1.10, 0.75, uv.y);
    float3 color = float3(light * 0.95, light * 0.98, light * 1.08);

    return half4(dither(color, fragCoord), 1.0);
}
"""
