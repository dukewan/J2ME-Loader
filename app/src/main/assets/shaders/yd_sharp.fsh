// 游典 像素 / 整数倍: every game pixel a whole, even block, blended only across its seam (so a scale
// that isn't a whole number shows no uneven rows; at a whole number it's plain nearest).
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
uniform sampler2D sampler0;
uniform vec2 u_texelDelta;
uniform vec2 u_content;
uniform vec2 u_outScale;
varying vec2 v_texcoord0;

void main() {
    vec2 p = v_texcoord0 / u_texelDelta - 0.5;
    vec2 i = floor(p);
    vec2 f = clamp((p - i - 0.5) * u_outScale + 0.5, 0.0, 1.0);
    vec2 q = clamp(i + 0.5 + f, vec2(0.5), u_content - 0.5);
    gl_FragColor = vec4(texture2D(sampler0, q * u_texelDelta).rgb, 1.0);
}
