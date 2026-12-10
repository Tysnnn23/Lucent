package app.lucent.launcher.glass

import androidx.annotation.VisibleForTesting

/**
 * The optics of a slab of glass, in one pass over what is behind it.
 *
 * Towards its rim the slab is curved, like the edge of a lens: there it shows what lies
 * further in, squeezed, and splits it slightly into colours. The same curved band catches
 * the light on the side that faces it and on the opposite one, and is shaded between the two,
 * which is what makes the slab read as thick rather than as a tinted rectangle.
 */
internal object LensShader {
    const val KEY = "LucentLens"

    /** The name the backdrop goes by in [source]. */
    const val CONTENT = "content"

    /**
     * The renderer used by tests on a computer predates `shader.eval()`; it only knows the
     * older spelling, which no phone accepts any more.
     */
    @VisibleForTesting
    var legacySampling = false

    val source: String
        get() = if (legacySampling) LEGACY else MODERN

    private const val MODERN = """
uniform shader content;

uniform float2 size;
uniform float2 offset;
uniform float4 radii;
uniform float bevel;
uniform float bend;
uniform float spread;
uniform float2 light;
uniform float glow;
uniform float shade;

float radiusAt(float2 p, float4 r) {
    if (p.x >= 0.0) {
        if (p.y <= 0.0) return r.y;
        else return r.z;
    } else {
        if (p.y <= 0.0) return r.x;
        else return r.w;
    }
}

float sdRoundedRect(float2 p, float2 halfSize, float radius) {
    float2 corner = abs(p) - (halfSize - float2(radius));
    float outside = length(max(corner, 0.0)) - radius;
    float inside = min(max(corner.x, corner.y), 0.0);
    return outside + inside;
}

float2 normalOf(float2 p, float2 halfSize, float radius) {
    float2 corner = abs(p) - (halfSize - float2(radius));
    if (corner.x >= 0.0 || corner.y >= 0.0) {
        return sign(p) * normalize(max(corner, 0.0));
    } else {
        float alongX = step(corner.y, corner.x);
        return sign(p) * float2(alongX, 1.0 - alongX);
    }
}

half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 p = (coord + offset) - halfSize;
    float radius = radiusAt(p, radii);
    float depth = -sdRoundedRect(p, halfSize, radius);
    if (depth >= bevel) {
        return content.eval(coord);
    }

    // 1 at the very edge, 0 where the slab becomes flat; the surface follows a quarter circle.
    float t = 1.0 - clamp(depth / bevel, 0.0, 1.0);
    float curve = 1.0 - sqrt(1.0 - t * t);
    float2 normal = normalOf(p, halfSize, min(radius * 1.5, min(halfSize.x, halfSize.y)));
    float2 inward = normalize(normal + p / max(length(p), 1.0));
    float2 shift = curve * bend * inward;

    float4 color = content.eval(coord - shift);
    if (spread > 0.0) {
        color.r = content.eval(coord - shift * (1.0 + spread)).r;
        color.b = content.eval(coord - shift * (1.0 - spread)).b;
    }

    float facing = abs(dot(normal, light));
    float lit = facing * sqrt(facing);
    float band = t * t;
    color.rgb = color.rgb * (1.0 - shade * band * (1.0 - lit));
    color.rgb = color.rgb + float3(glow * band * (0.2 + 0.8 * lit)) * color.a;
    return half4(min(color, float4(1.0)));
}
"""

    private val LEGACY = MODERN.replace("content.eval(", "sample(content, ")
}
