#version 330
#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <lensui:clip_test.glsl>

uniform sampler2D Sampler0;
in float sphericalVertexDistance;
in float cylindricalVertexDistance;
in vec4 vertexColor;
in vec4 lightMapColor;
in vec4 overlayColor;
in vec2 texCoord0;
out vec4 fragColor;

void main() {
    if (lensClipped()) discard;
    vec4 sampleColor = texture(Sampler0, texCoord0);
#ifdef ALPHA_CUTOUT
    if (sampleColor.a < ALPHA_CUTOUT) discard;
#endif
    vec4 shaded = sampleColor * vertexColor * ColorModulator;
    shaded.rgb = mix(overlayColor.rgb, shaded.rgb, overlayColor.a);
    fragColor = apply_fog(shaded * lightMapColor, sphericalVertexDistance, cylindricalVertexDistance,
        FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
