// 游典 两边, second pass: the small picture spread over the whole screen, softened and dimmed.
precision mediump float;
uniform sampler2D sampler0;
uniform vec2 u_step; // one texel of the small picture
varying vec2 v_texcoord0;

void main() {
    vec3 c = texture2D(sampler0, v_texcoord0).rgb * 0.25;
    c += texture2D(sampler0, v_texcoord0 + vec2(u_step.x, 0.0)).rgb * 0.125;
    c += texture2D(sampler0, v_texcoord0 - vec2(u_step.x, 0.0)).rgb * 0.125;
    c += texture2D(sampler0, v_texcoord0 + vec2(0.0, u_step.y)).rgb * 0.125;
    c += texture2D(sampler0, v_texcoord0 - vec2(0.0, u_step.y)).rgb * 0.125;
    c += texture2D(sampler0, v_texcoord0 + u_step).rgb * 0.0625;
    c += texture2D(sampler0, v_texcoord0 - u_step).rgb * 0.0625;
    c += texture2D(sampler0, v_texcoord0 + vec2(u_step.x, -u_step.y)).rgb * 0.0625;
    c += texture2D(sampler0, v_texcoord0 + vec2(-u_step.x, u_step.y)).rgb * 0.0625;
    gl_FragColor = vec4(c * 0.42, 1.0);
}
