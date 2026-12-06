// All intersections are in the SDK's user world (stage meters). The compiler's
// internal world is camera-relative; worldFromViewMatrix[viewID] selects the eye.
highp float apertureScalar(int column, int row) {
    highp uvec3 b = uvec3(texelFetch(materialParams_apertureMap, ivec2(column, row), 0).rgb * 255.0 + 0.5);
    return uintBitsToFloat((b.r << 24u) | (b.g << 16u) | (b.b << 8u));
}
highp vec4 apertureRow(int column, int row) {
    return vec4(apertureScalar(column,row), apertureScalar(column+1,row),
                apertureScalar(column+2,row), apertureScalar(column+3,row));
}
void clipWidgetApertures() {
    if (materialParams.apertureCount == 0) return;
    highp vec3 eye = (getWorldToUserWorldMatrix() * vec4(getWorldCameraPosition(), 1.0)).xyz;
    highp vec3 ray = getUserWorldPosition() - eye;
    highp float coverage = 0.0;
    for (int i = 0; i < materialParams.apertureCount; ++i) {
        highp vec4 plane = i == 0 ? materialParams.plane0 : apertureRow(0,i);
        highp float d = dot(plane.xyz,ray);
        if (d == 0.0) continue;
        highp float t = -dot(plane,vec4(eye,1.0)) / d;
        if (t <= 0.0 || t >= 1.0) continue;
        highp vec4 hit = vec4(eye + t*ray,1.0);
        highp vec4 u = i == 0 ? materialParams.u0 : apertureRow(4,i);
        highp vec4 v = i == 0 ? materialParams.v0 : apertureRow(8,i);
        highp vec2 uv = vec2(dot(hit,u),dot(hit,v));
        if (any(lessThan(uv,vec2(0.0))) || any(greaterThan(uv,vec2(1.0)))) continue;
        ivec2 extent = textureSize(materialParams_apertureCoverage,0);
        int columns = extent.x / 128;
        highp vec2 texel = vec2(i % columns, i / columns) * 128.0 + 0.5 + uv*127.0;
        coverage = max(coverage,textureLod(materialParams_apertureCoverage,texel/vec2(extent),0.0).r);
        if (coverage >= 1.0) discard;
    }
    if (coverage > 0.0) {
        // Ordered coverage only in the soft rim; no animated seed or noise texture.
        ivec2 p = ivec2(gl_FragCoord.xy) & 3;
        int a = ((p.x ^ p.y) & 1)*2 + (p.y & 1);
        int b = (((p.x ^ p.y) >> 1) & 1)*2 + ((p.y >> 1) & 1);
        if (coverage > (float(4*a+b)+0.5)/16.0) discard;
    }
}
