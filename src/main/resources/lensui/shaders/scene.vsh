#version 330
#extension GL_ARB_separate_shader_objects : require
#include <minecraft:projection.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <lensui:clip.glsl>
#ifdef LENS_WORLD
#include <minecraft:fog.glsl>
#include <minecraft:sample_lightmap.glsl>
uniform sampler2D Sampler2;
layout(location=3) in ivec2 UV2;
layout(location=0) out float sphericalVertexDistance;
layout(location=1) out float cylindricalVertexDistance;
#endif
layout(location=0) in vec3 Position;
layout(location=1) in vec4 Color;
layout(location=2) in vec2 UV0;
layout(location=2) out vec4 vertexColor;
layout(location=3) out vec2 texCoord0;
layout(location=4) out vec2 lensCorner;
layout(location=5) flat out vec4 lensCrop;
layout(location=6) flat out int lensStyle;
layout(location=7) flat out vec2 lensPointer;
layout(location=8) flat out float lensGlyphPx;

void main() {
    lensStyle = -1;
    lensPointer = vec2(-100.);
    lensGlyphPx = 0.;
#ifdef LENS_WORLD
    // Since 26.3 a background is a white font quad. Our private, background-only
    // displays carry light 7/7. A tooltip shares its display with normal glyphs.
    int alpha = int(round(Color.a * 255.));
    if (lensStage() && ProjMat[3][3] == 0. &&
        (UV2 == ivec2(112) || (alpha == 166 && abs(lensVertex(Position).z + 1.82) < .01))) {
        texCoord0 = UV0;
        @BACKGROUND@
        return;
    }
#endif
    @TEXT@
}
