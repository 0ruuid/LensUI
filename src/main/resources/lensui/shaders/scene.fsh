#version 330
#extension GL_ARB_separate_shader_objects : require
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:globals.glsl>
#include <minecraft:oit.glsl>
#ifdef LENS_WORLD
#include <minecraft:fog.glsl>
layout(location=0) in float sphericalVertexDistance;
layout(location=1) in float cylindricalVertexDistance;
#endif
uniform sampler2D Sampler0;
layout(location=2) in vec4 vertexColor;
layout(location=3) in vec2 texCoord0;
layout(location=4) in vec2 lensCorner;
layout(location=5) flat in vec4 lensCrop;
layout(location=6) flat in int lensStyle;
layout(location=7) flat in vec2 lensPointer;
layout(location=8) flat in float lensGlyphPx;
@OUTPUT@
@SHAPES@
void main() {
#ifdef LENS_WORLD
    if (lensStyle >= 0) {
        @BACKGROUND@
        return;
    }
#endif
    @TEXT@
}
