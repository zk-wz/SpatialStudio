#version 100
//_DEFINES_
#if defined(EXTERNAL)
#extension GL_OES_EGL_image_external : require
#endif

precision highp float;
#if defined(EXTERNAL)
uniform samplerExternalOES tex;
#else
uniform sampler2D tex;
#endif
uniform float alpha;
uniform vec4 content_rect;
uniform float corner_radius;
uniform float target_height;
varying vec2 v_coords;
#if defined(DEBUG_FLAGS)
uniform float tint;
#endif

void main() {
    vec4 color = texture2D(tex, v_coords);
#if defined(NO_ALPHA)
    color.a = 1.0;
#endif
    color *= alpha;

    // Final target coordinates, independent of the FBO's vertical flip.
    vec2 p = vec2(gl_FragCoord.x, target_height - gl_FragCoord.y) - content_rect.xy;
    vec2 size = content_rect.zw;
    float radius = min(corner_radius, min(size.x, size.y) * 0.5);
    // Preserve popups/transients outside the root geometry, as before.
    if (radius > 0.0 && p.x >= 0.0 && p.y >= 0.0 && p.x < size.x && p.y < size.y) {
        vec2 q = abs(p - size * 0.5) - (size * 0.5 - vec2(radius));
        if (q.x > 0.0 && q.y > 0.0) {
            float distance = length(q) - radius;
            // A one-physical-pixel coverage ramp keeps the interior sharp.
            // Scale premultiplied RGB together with alpha to avoid dark halos.
            color *= clamp(0.5 - distance, 0.0, 1.0);
        }
    }
#if defined(DEBUG_FLAGS)
    if (tint == 1.0)
        color = vec4(0.0, 0.2, 0.0, 0.2) + color * 0.8;
#endif
    gl_FragColor = color;
}
