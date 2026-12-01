// 游典 两边, first pass: the game's picture squeezed into a small texture, 5 × 5 taps a pixel.
precision mediump float;
uniform sampler2D sampler0;
uniform vec2 u_step; // a tap apart, in texture coordinates
uniform vec2 u_max;  // the picture's far corner, in texture coordinates
varying vec2 v_texcoord0;

void main() {
    vec3 c = vec3(0.0);
    for (int y = -2; y <= 2; y++) {
        for (int x = -2; x <= 2; x++) {
            c += texture2D(sampler0, clamp(v_texcoord0 + vec2(float(x), float(y)) * u_step, vec2(0.0), u_max)).rgb;
        }
    }
    gl_FragColor = vec4(c / 25.0, 1.0);
}
