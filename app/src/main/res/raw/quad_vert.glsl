#version 300 es
layout(location = 0) in vec2 aPosition;
layout(location = 1) in vec2 aTexCoord;

uniform vec4 uQuadBounds; // (centerX, centerY, halfW, halfH) in NDC [-1, 1]

out vec2 vUv;

void main() {
    vec2 pos = uQuadBounds.xy + aPosition * uQuadBounds.zw;
    gl_Position = vec4(pos, 0.0, 1.0);
    vUv = aTexCoord;
}
