#version 330
#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>
#moj_import <lensui:clip.glsl>
in vec3 Position;
in vec2 UV0;
out float sphericalVertexDistance;
out float cylindricalVertexDistance;
out vec2 texCoord0;
flat out vec4 lensClip;
void main() {
    bool stage=lensStage() && ProjMat[3][3]==0.0;
    vec3 position = Position;
    lensClip = LENS_NO_CLIP;
    if (stage) {
        vec3 view = lensClippedView(position, ProjMat, lensClip);
        gl_Position = lensProject(view, ProjMat);
    } else {
        gl_Position = ProjMat * (ModelViewMat * vec4(Position, 1.0));
    }
    sphericalVertexDistance=fog_spherical_distance(position);
    cylindricalVertexDistance=fog_cylindrical_distance(position);
    texCoord0=(TextureMat*vec4(UV0,0.0,1.0)).xy;
}
