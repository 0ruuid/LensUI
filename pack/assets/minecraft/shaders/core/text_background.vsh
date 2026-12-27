#version 330
#moj_import <minecraft:projection.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <lensui:clip.glsl>
#ifndef IS_SEE_THROUGH
#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:sample_lightmap.glsl>
in ivec2 UV2;
uniform sampler2D Sampler2;
out float sphericalVertexDistance;
out float cylindricalVertexDistance;
#endif
in vec3 Position;
in vec4 Color;
out vec4 vertexColor;
out vec2 lensUV;
flat out int lensStyle;
flat out vec2 lensPointer;
flat out float lensGlyphPx;
flat out vec4 lensClip;
void main() {
    bool stage = lensStage() && ProjMat[3][3] == 0.0;
    vec4 v = ModelViewMat * vec4(Position,1.0);
    lensStyle = 0;
    lensPointer = vec2(-100.0);
    lensUV = vec2(0.0);
    lensGlyphPx = 0.0;
    lensClip = LENS_NO_CLIP;
    vertexColor = Color;
    vec3 position = Position;
#ifndef IS_SEE_THROUGH
    if(!stage) vertexColor *= sample_lightmap(Sampler2, UV2);
#endif
    if(stage) {
        v = vec4(lensClippedView(position, ProjMat, lensClip), 1.0);
        ivec3 stamp = ivec3(round(Color.rgb * 255.0));
        // Only the four distinct corners matter. First vertex may be any phase;
        // the fragment pass recovers horizontal and vertical from screen gradients.
        int corner = gl_VertexID % 4;
        lensUV = vec2(corner >= 2 ? 1.0 : 0.0, (corner==1 || corner==2) ? 1.0 : 0.0);
        lensStyle = 4;
        vec2 delta = clamp(lensAngles(ModelViewMat)*lensPointerGain(),vec2(-240,-135),vec2(239.99,134.99));
        int coverage=int(round(Color.a*255.0));
        if(coverage<=160) vertexColor.a=Color.a*(255.0/160.0);
        if(coverage>=161 && coverage<=165){
            // 7 input well, 8 flat, 9 pressed, 10 disabled, 11 panel frame.
            lensStyle=coverage-154;
            vertexColor.a=1.0;
        }
        if(coverage==166) {
            lensStyle=12;
            float glyphUnit = float(stamp.g * 256 + stamp.b) / 65536.0;
            vec4 glyph = lensProject(vec3(glyphUnit,0.0,v.z),ProjMat);
            lensGlyphPx = 0.5 * ScreenSize.x * glyph.x / glyph.w;
            vertexColor=vec4(16.0,6.0,17.0,240.0)/255.0;
            if(stamp.r>0) vertexColor.a *= float(stamp.r)/255.0;
        }
        if(stamp.r == 253 && stamp.g == 15 && (stamp.b >= 197 && stamp.b <= 199) && abs(v.z+1.45)<0.01) {
            // A candidate control uses the clip channel as an inclusive/exclusive
            // hit rectangle. Never clip the pointer itself at its edges.
            vec4 hotspot = lensProject(vec3(delta*vec2(1,-1)*LENS_STAGE_UNIT*lensStageScale(),-1.0),ProjMat);
            vec2 cursorPx = (0.5 + 0.5*hotspot.xy/hotspot.w) * ScreenSize;
            if (cursorPx.x < lensClip.x || cursorPx.x >= lensClip.z ||
                cursorPx.y <= lensClip.y || cursorPx.y > lensClip.w) stamp.b = 197;
            lensClip = LENS_NO_CLIP;
            // Use only the corner signs. All four vertices share a frame-local
            // hotspot; no tick interpolation or position-dependent quad stretch.
            lensUV = vec2(step(0.0,v.x),step(0.0,-v.y));
            vec2 bearing = stamp.b == 198 ? vec2(0) : (stamp.b == 199 ? vec2(1.5,6.7) : vec2(5.5,6.4));
            vec2 cornerOffset = (lensUV - 0.5) * vec2(16.0,18.0);
            v.xy = (delta + bearing + cornerOffset) * vec2(1,-1) * (-v.z) * LENS_STAGE_UNIT * lensStageScale();
            lensStyle = stamp.b == 198 ? 5 : (stamp.b == 199 ? 6 : 1);
        } else if((coverage==167 || coverage==168 || (coverage>=170 && coverage<=250)) && -v.z>1.95 && -v.z<5.81) {
            vertexColor.a=1.0;
            // 167: instant outline, with the authored face color still animated by the server.
            if(coverage==167) lensStyle=13;
            if(coverage==168) lensStyle=7;
            vec4 hit = lensProject(vec3(delta*vec2(1,-1)*LENS_STAGE_UNIT*lensStageScale(),-1.0),ProjMat);
            if(!lensEditing()) lensPointer = (0.5 + 0.5*hit.xy/hit.w) * ScreenSize;
        } else if(abs(v.z+6.5)<0.01) {
            lensStyle = 2;
        } else if(abs(v.z+7.5)<0.01) {
            lensStyle = 3;
            gl_Position = ProjMat * vec4(0.0,0.0,-12.0,1.0); gl_Position.xy = sign(v.xy) * gl_Position.w;
            return;
        }
    }
#ifndef IS_SEE_THROUGH
    sphericalVertexDistance = fog_spherical_distance(position);
    cylindricalVertexDistance = fog_cylindrical_distance(position);
#endif
    gl_Position = stage ? lensProject(v.xyz,ProjMat) : ProjMat * v;
}
