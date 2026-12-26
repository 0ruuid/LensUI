#version 330
#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <lensui:clip_test.glsl>

uniform sampler2D Sampler0;
#ifdef DISSOLVE
uniform sampler2D DissolveMaskSampler;
#endif
in float sphericalVertexDistance;
in float cylindricalVertexDistance;
#ifdef PER_FACE_LIGHTING
in vec4 vertexPerFaceColorBack;
in vec4 vertexPerFaceColorFront;
#else
in vec4 vertexColor;
#endif
#ifndef EMISSIVE
in vec4 lightMapColor;
#endif
#ifndef NO_OVERLAY
in vec4 overlayColor;
#endif
in vec2 texCoord0;
out vec4 fragColor;

void main() {
    if (lensClipped()) discard;
    vec4 sampleColor = texture(Sampler0, texCoord0);
#ifdef ALPHA_CUTOUT
    if (sampleColor.a < ALPHA_CUTOUT) discard;
#endif
#ifdef PER_FACE_LIGHTING
    vec4 tint = gl_FrontFacing ? vertexPerFaceColorFront : vertexPerFaceColorBack;
#else
    vec4 tint = vertexColor;
#endif
#ifdef DISSOLVE
    if (tint.a < texture(DissolveMaskSampler, texCoord0).a) discard;
    tint.a = 1.0;
#endif
    vec4 shaded = sampleColor * tint * ColorModulator;
#ifndef NO_OVERLAY
    shaded.rgb = mix(overlayColor.rgb, shaded.rgb, overlayColor.a);
#endif
#ifndef EMISSIVE
    shaded *= lightMapColor;
#endif
    fragColor = apply_fog(shaded, sphericalVertexDistance, cylindricalVertexDistance,
        FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
