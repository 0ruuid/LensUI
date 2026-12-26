#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>
#moj_import <minecraft:light.glsl>
#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:sample_lightmap.glsl>
#moj_import <lensui:clip.glsl>
in vec3 Position;
in vec4 Color;
in vec2 UV0;
in vec3 Normal;
in ivec2 UV1;
in ivec2 UV2;
out vec2 texCoord0;
out float sphericalVertexDistance;
out float cylindricalVertexDistance;
flat out vec4 lensClip;
#ifndef NO_OVERLAY
uniform sampler2D Sampler1;
out vec4 overlayColor;
#endif
#ifndef EMISSIVE
uniform sampler2D Sampler2;
out vec4 lightMapColor;
#endif
#ifdef PER_FACE_LIGHTING
out vec4 vertexPerFaceColorFront;
out vec4 vertexPerFaceColorBack;
#else
out vec4 vertexColor;
#endif
void main() {
    bool stage=lensStage() && ProjMat[3][3]==0.0;
    vec3 position = Position;
    lensClip = LENS_NO_CLIP;
    if (stage) {
        vec3 view = lensClippedView(position, ProjMat, lensClip);
        // Legacy servers send a private shield as the hold/release handle, even
        // through ViaVersion. Reject first-person geometry, not avatar equipment.
        gl_Position = view.z > -1.0 ? vec4(2,2,2,1) : lensProject(view, ProjMat);
    } else {
        gl_Position = ProjMat * (ModelViewMat * vec4(Position, 1.0));
    }
    if(lensStage() && ProjMat[3][3]!=0.0) gl_Position=vec4(2,2,2,1);
    sphericalVertexDistance=fog_spherical_distance(position);
    cylindricalVertexDistance=fog_cylindrical_distance(position);
    texCoord0=UV0;
#ifdef APPLY_TEXTURE_MATRIX
    texCoord0=(TextureMat*vec4(UV0,0,1)).xy;
#endif
#ifndef NO_OVERLAY
    overlayColor=texelFetch(Sampler1,UV1,0);
#endif
#ifndef EMISSIVE
    lightMapColor=stage ? vec4(1.0) : sample_lightmap(Sampler2,UV2);
#endif
#ifdef PER_FACE_LIGHTING
    vec2 facing=minecraft_compute_light(Light0_Direction,Light1_Direction,Normal);
    vertexPerFaceColorFront=minecraft_mix_light_separate(facing,Color);
    vertexPerFaceColorBack=minecraft_mix_light_separate(-facing,Color);
#elif defined(NO_CARDINAL_LIGHTING)
    vertexColor=Color;
#else
    vertexColor=minecraft_mix_light(Light0_Direction,Light1_Direction,Normal,Color);
#endif
#ifdef LENS_ITEM_PASS
    // Keep a little directional shading so block item models retain their shape.
    if(stage) {
#ifdef PER_FACE_LIGHTING
        vertexPerFaceColorFront=mix(vertexPerFaceColorFront,Color,0.78);
        vertexPerFaceColorBack=mix(vertexPerFaceColorBack,Color,0.78);
#else
        vertexColor=mix(vertexColor,Color,0.78);
#endif
    }
#elif !defined(PER_FACE_LIGHTING) && !defined(NO_CARDINAL_LIGHTING)
    if(stage) vertexColor=mix(vertexColor,Color,0.35);
#endif
}
