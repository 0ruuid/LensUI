#version 330
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>
#moj_import <lensui:stage.glsl>
in vec3 Position;
in vec2 UV0;
in vec4 Color;
out vec2 texCoord0;
out vec4 vertexColor;
out vec2 lensCorner;
out vec2 lensPoint;
flat out float lensHalfHeight;
void main() {
    gl_Position = ProjMat * (ModelViewMat * vec4(Position,1.0));
    texCoord0 = UV0;
    vertexColor = Color;
    lensHalfHeight = 0.0;
    lensPoint = vec2(0.0);
    lensCorner = vec2(0.0);
    if (lensStage() && ProjMat[3][3]!=0.0) {
        // The vanilla pause menu shares this pass with the HUD. Never move
        // individual corners out of the viewport based on their positions.
        vec2 halfSize = 1.0/abs(vec2(ProjMat[0][0],ProjMat[1][1]));
        lensHalfHeight = lensEditing() ? -1.0 : halfSize.y;
        lensPoint = gl_Position.xy * halfSize;
        int corner = gl_VertexID % 4;
        lensCorner = vec2(corner>=2 ? 1.0:0.0, corner==1 || corner==2 ? 1.0:0.0);
    }
}
