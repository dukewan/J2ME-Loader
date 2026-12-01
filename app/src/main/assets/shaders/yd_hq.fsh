// 游典 高清: Scale3x (AdvMAME3x, Andrea Mazzoleni's algorithm) smoothing the staircases of pixel art,
// then shown sharp: each third of a game pixel stays whole, blended only across its seam.
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
uniform sampler2D sampler0;
uniform vec2 u_texelDelta; // 1 / the bitmap's size
uniform vec2 u_content;    // the game's picture, in pixels
uniform vec2 u_outScale;   // screen pixels per game pixel
varying vec2 v_texcoord0;

vec3 px(vec2 p) {
    p = clamp(p, vec2(0.0), u_content - 1.0);
    return texture2D(sampler0, (p + 0.5) * u_texelDelta).rgb;
}

bool eq(vec3 a, vec3 b) {
    vec3 d = abs(a - b);
    return d.r + d.g + d.b < 0.04;
}

vec3 sub(vec2 q) {
    vec2 p = floor((q + 0.5) / 3.0);
    vec2 k = q - p * 3.0;
    vec3 E = px(p);
    vec3 B = px(p + vec2(0.0, -1.0));
    vec3 D = px(p + vec2(-1.0, 0.0));
    vec3 F = px(p + vec2(1.0, 0.0));
    vec3 H = px(p + vec2(0.0, 1.0));
    if (eq(B, H) || eq(D, F)) return E;
    vec3 A = px(p + vec2(-1.0, -1.0));
    vec3 C = px(p + vec2(1.0, -1.0));
    vec3 G = px(p + vec2(-1.0, 1.0));
    vec3 I = px(p + vec2(1.0, 1.0));
    bool db = eq(D, B);
    bool bf = eq(B, F);
    bool dh = eq(D, H);
    bool hf = eq(H, F);
    if (k.y < 0.5) {
        if (k.x < 0.5) return db ? D : E;
        if (k.x < 1.5) return ((db && !eq(E, C)) || (bf && !eq(E, A))) ? B : E;
        return bf ? F : E;
    } else if (k.y < 1.5) {
        if (k.x < 0.5) return ((db && !eq(E, G)) || (dh && !eq(E, A))) ? D : E;
        if (k.x < 1.5) return E;
        return ((bf && !eq(E, I)) || (hf && !eq(E, C))) ? F : E;
    }
    if (k.x < 0.5) return dh ? D : E;
    if (k.x < 1.5) return ((dh && !eq(E, I)) || (hf && !eq(E, G))) ? H : E;
    return hf ? F : E;
}

void main() {
    vec2 g = v_texcoord0 / u_texelDelta * 3.0 - 0.5;
    vec2 i = floor(g);
    vec2 f = clamp((g - i - 0.5) * (u_outScale / 3.0) + 0.5, 0.0, 1.0);
    bool fx = f.x <= 0.0 || f.x >= 1.0;
    bool fy = f.y <= 0.0 || f.y >= 1.0;
    vec2 o = step(0.5, f);
    vec3 c;
    if (fx && fy) {
        c = sub(i + o);
    } else if (fy) {
        c = mix(sub(i + vec2(0.0, o.y)), sub(i + vec2(1.0, o.y)), f.x);
    } else if (fx) {
        c = mix(sub(i + vec2(o.x, 0.0)), sub(i + vec2(o.x, 1.0)), f.y);
    } else {
        c = mix(mix(sub(i), sub(i + vec2(1.0, 0.0)), f.x),
                mix(sub(i + vec2(0.0, 1.0)), sub(i + vec2(1.0, 1.0)), f.x), f.y);
    }
    gl_FragColor = vec4(c, 1.0);
}
