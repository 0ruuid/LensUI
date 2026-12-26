#version 330
#extension GL_ARB_separate_shader_objects : require
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:fog.glsl>
#include <minecraft:oit.glsl>
#include <lensui:clip_test.glsl>
uniform sampler2D Sampler0;
#ifdef DISSOLVE
uniform sampler2D DissolveMaskSampler;
#endif
#ifdef GLINT
#include <minecraft:globals.glsl>
uniform sampler2D GlintSampler;
in vec2 texCoordGlint;
#endif
in float sphericalVertexDistance;
in float cylindricalVertexDistance;
#ifdef PER_FACE_LIGHTING
in vec4 vertexPerFaceColorFront;
in vec4 vertexPerFaceColorBack;
#else
in vec4 vertexColor;
#endif
#if !defined(EMISSIVE) && !defined(OIT_ALPHA_ONLY)
in vec4 lightMapColor;
#endif
#if !defined(NO_OVERLAY) && !defined(OIT_ALPHA_ONLY)
in vec4 overlayColor;
#endif
in vec2 texCoord0;
#define LENS_WORLD
@OUTPUT@
void main() {
    if (lensClipped()) discard;
    vec4 pixel = texture(Sampler0, texCoord0);
#ifdef OIT_ADDITIVE
    pixel.a = min(.99, pixel.a);
#endif
#ifdef ALPHA_CUTOUT
    if (pixel.a < ALPHA_CUTOUT) discard;
#endif
#ifdef PER_FACE_LIGHTING
    vec4 tint = gl_FrontFacing ? vertexPerFaceColorFront : vertexPerFaceColorBack;
#else
    vec4 tint = vertexColor;
#endif
#ifdef DISSOLVE
    if (tint.a < texture(DissolveMaskSampler, texCoord0).a) discard;
    tint.a = 1.;
#endif
    vec4 shaded = pixel * tint * ColorModulator;
#if !defined(NO_OVERLAY) && !defined(OIT_ALPHA_ONLY)
    shaded.rgb = mix(overlayColor.rgb, shaded.rgb, overlayColor.a);
#endif
#if !defined(EMISSIVE) && !defined(OIT_ALPHA_ONLY)
    shaded *= lightMapColor;
#endif
#ifdef GLINT
    vec3 shine = texture(GlintSampler, texCoordGlint).rgb * GlintAlpha;
    shaded.rgb += shine * shine;
    shaded.a = max(shaded.a, GlintAlpha);
#endif
    lensFinish(shaded);
}
