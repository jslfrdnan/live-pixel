#version 300 es
precision mediump float;

in vec2 vUv;

uniform sampler2D uSheetTex;
uniform vec4 uFrameRect;  // Normalized atlas sub-rect (u, v, uW, vH)
uniform float uOpacity;
uniform float uFlash;     // 0.0 normal .. 1.0 bright tap highlight

out vec4 fragColor;

void main() {
    vec2 atlasUv = uFrameRect.xy + vUv * uFrameRect.zw;
    vec4 texel = texture(uSheetTex, atlasUv);
    if (texel.a < 0.02) discard;

    vec3 rgb = mix(texel.rgb, vec3(1.0), uFlash * 0.45);
    fragColor = vec4(rgb, texel.a * uOpacity);
}
