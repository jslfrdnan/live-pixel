#version 300 es
precision highp float;

in vec2 vUv;

uniform sampler2D uBgTex;
uniform vec4 uFrameRect;  // Normalized atlas sub-rect (u, v, uW, vH)
uniform vec2 uCropScale;  // Aspect-correct center-crop + zoom scale
uniform vec2 uPanOffset;  // Normalized pan offset
uniform float uDim;       // 0.0 .. 0.75
uniform float uVignette;  // 0.0 .. 1.0

out vec4 fragColor;

void main() {
    vec2 centered = (vUv - 0.5) * uCropScale + 0.5 + uPanOffset;
    vec2 clamped = clamp(centered, vec2(0.001), vec2(0.999));
    vec2 atlasUv = uFrameRect.xy + clamped * uFrameRect.zw;
    vec3 color = texture(uBgTex, atlasUv).rgb;

    float dist = distance(vUv, vec2(0.5));
    float vig = 1.0 - smoothstep(0.35, 0.88, dist) * uVignette * 0.65;
    color *= (1.0 - uDim) * vig;

    fragColor = vec4(color, 1.0);
}
