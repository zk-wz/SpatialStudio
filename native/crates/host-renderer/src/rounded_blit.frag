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
uniform float max_v;
uniform vec4 content_rect;
uniform float corner_radius;
uniform float target_height;
uniform float target_width;
uniform float mask_blend;
uniform float edge_left;
uniform float edge_right;
uniform float edge_top;
uniform float edge_bottom;
uniform float edge_fade;
uniform sampler2D mask0;
uniform float enabled0;
uniform vec3 a0;
uniform vec3 b0;
uniform vec3 c0;
uniform sampler2D mask1;
uniform float enabled1;
uniform vec3 a1;
uniform vec3 b1;
uniform vec3 c1;
uniform sampler2D mask2;
uniform float enabled2;
uniform vec3 a2;
uniform vec3 b2;
uniform vec3 c2;
uniform sampler2D mask3;
uniform float enabled3;
uniform vec3 a3;
uniform vec3 b3;
uniform vec3 c3;
uniform sampler2D mask4;
uniform float enabled4;
uniform vec3 a4;
uniform vec3 b4;
uniform vec3 c4;
uniform sampler2D mask5;
uniform float enabled5;
uniform vec3 a5;
uniform vec3 b5;
uniform vec3 c5;
varying vec2 v_coords;
#if defined(DEBUG_FLAGS)
uniform float tint;
#endif

// Match AGSL's row-major projective coordinates, positive depth and outside-aperture zero.
vec2 projectMask(vec3 a,vec3 b,vec3 c,vec3 p) {
    float z=dot(c,p);
    if(z<=0.00001)return vec2(-1.0);
    return vec2(dot(a,p),dot(b,p))/z;
}
float insideMask(vec2 uv) {return float(uv.x>=0.0 && uv.y>=0.0 && uv.x<=1.0 && uv.y<=1.0);}

void main() {
    vec4 color = texture2D(tex, vec2(v_coords.x, min(v_coords.y, max_v)));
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
    // Host outer-edge fade: same half-axis ramp as the Compose body path.
    float edge_width_x = max(edge_fade * size.x, 1.0);
    float edge_width_y = max(edge_fade * size.y, 1.0);
    float edge_alpha = 1.0;
    if (edge_left > 0.5) edge_alpha *= smoothstep(0.0, edge_width_x, p.x);
    if (edge_right > 0.5) edge_alpha *= smoothstep(0.0, edge_width_x, size.x - p.x);
    if (edge_top > 0.5) edge_alpha *= smoothstep(0.0, edge_width_y, p.y);
    if (edge_bottom > 0.5) edge_alpha *= smoothstep(0.0, edge_width_y, size.y - p.y);
    color *= edge_alpha;
    // Sample shared caster fields directly; no receiver-mask raster or extra projection pass.
    vec3 receiver=vec3(gl_FragCoord.x/target_width,(target_height-gl_FragCoord.y)/target_height,1.0);
    float current=1.0;
    float previous=1.0;
    if(enabled0>0.5) {vec2 uv=projectMask(a0,b0,c0,receiver);if(insideMask(uv)>0.5)current*=1.0-texture2D(mask0,uv).r;}
    if(enabled1>0.5) {vec2 uv=projectMask(a1,b1,c1,receiver);if(insideMask(uv)>0.5)current*=1.0-texture2D(mask1,uv).r;}
    if(enabled2>0.5) {vec2 uv=projectMask(a2,b2,c2,receiver);if(insideMask(uv)>0.5)current*=1.0-texture2D(mask2,uv).r;}
    if(enabled3>0.5) {vec2 uv=projectMask(a3,b3,c3,receiver);if(insideMask(uv)>0.5)previous*=1.0-texture2D(mask3,uv).r;}
    if(enabled4>0.5) {vec2 uv=projectMask(a4,b4,c4,receiver);if(insideMask(uv)>0.5)previous*=1.0-texture2D(mask4,uv).r;}
    if(enabled5>0.5) {vec2 uv=projectMask(a5,b5,c5,receiver);if(insideMask(uv)>0.5)previous*=1.0-texture2D(mask5,uv).r;}
    color*=1.0-clamp(mix(1.0-previous,1.0-current,mask_blend),0.0,1.0);
#if defined(DEBUG_FLAGS)
    if (tint == 1.0)
        color = vec4(0.0, 0.2, 0.0, 0.2) + color * 0.8;
#endif
    gl_FragColor = color;
}
