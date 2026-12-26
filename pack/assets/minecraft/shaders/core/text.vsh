#version 330
#moj_import <minecraft:projection.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <lensui:stage.glsl>
#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:sample_lightmap.glsl>
uniform sampler2D Sampler2;
in ivec2 UV2;
out float sphericalVertexDistance;
out float cylindricalVertexDistance;
#endif
in vec3 Position;
in vec2 UV0;
in vec4 Color;
out vec2 texCoord0;
out vec4 vertexColor;
out vec2 lensCorner;
flat out vec4 lensCrop;
void main() {
    vec4 v = ModelViewMat * vec4(Position,1.0);
    bool stage = lensStage() && ProjMat[3][3]==0.0;
    gl_Position = stage ? lensProject(lensVertex(Position),ProjMat) : ProjMat * v;
    texCoord0 = UV0;
    vertexColor = Color;
    lensCorner = vec2(0.5);
    lensCrop = vec4(0,0,1,1);
    // Only private cropped bitmap quads have this opacity. RGB carries the cut margins.
    int mode = int(round(Color.a*255.0));
    if(stage && mode>=247 && mode<=249) {
        ivec3 rgb=ivec3(round(Color.rgb*255.0));
        int bits=(rgb.r<<16)|(rgb.g<<8)|rgb.b;
        int c=gl_VertexID%4;
        lensCorner=vec2(c>=2 ? 1.0:0.0,(c==1 || c==2) ? 1.0:0.0);
        vec2 sides=vec2(bits>>12,bits&4095)/4095.;
        if(mode==247) lensCrop.xz=vec2(sides.x,1.-sides.y);
        else if(mode==248) lensCrop.yw=vec2(sides.x,1.-sides.y);
        else lensCrop=vec4(bits>>18,(bits>>12)&63,63-((bits>>6)&63),63-(bits&63))/63.;
        vertexColor=vec4(1.);
    }
#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
    sphericalVertexDistance = fog_spherical_distance(Position);
    cylindricalVertexDistance = fog_cylindrical_distance(Position);
    if(!stage) vertexColor *= sample_lightmap(Sampler2,UV2);
#endif
#ifndef IS_GUI
    // Split text programs also draw native screen labels without IS_GUI.
    // Suppress only the orthographic editor pass, never the display text.
    if (ProjMat[3][3] != 0.0 && lensEditing()) gl_Position = vec4(2,2,2,1);
#else
    if(lensStage()) {
        vec2 size=ceil(2.0/abs(vec2(ProjMat[0][0],ProjMat[1][1])));
        // Pass the HUD mask through to the fragment shader. A glyph straddling
        // a boundary must never be stretched across the native menu.
        lensCorner = vec2(Position.x-floor(size.x/2.0),size.y-Position.y);
        lensCrop = vec4(lensEditing() ? -2.0 : -1.0);
    }
#endif
}
