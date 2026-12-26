#version 330
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>
#moj_import <lensui:stage.glsl>
in vec3 Position;
in vec4 Color;
out vec4 vertexColor;
void main() {
    gl_Position = ProjMat * (ModelViewMat * vec4(Position,1.0));
    vertexColor = Color;
    if (lensEditing()) gl_Position=vec4(2,2,2,1);
}
