// 游典 手机壳: a flat colour (the bezel, its rim, the shadow round it).
precision mediump float;
uniform vec4 u_color;
varying vec2 v_texcoord0;

void main() {
    gl_FragColor = u_color;
}
