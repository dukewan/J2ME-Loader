// 游典 手机壳: a picture as it is, its alpha kept (blended over what's below).
precision mediump float;
uniform sampler2D sampler0;
varying vec2 v_texcoord0;

void main() {
    gl_FragColor = texture2D(sampler0, v_texcoord0);
}
