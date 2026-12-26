#moj_import <minecraft:globals.glsl>
// Camera.tick eases eye height between the stationary player (1.62) and the
// editor's TextDisplay (0). CameraOffset is floor(eye) - eye, not the fraction.
// The X signature leaves a small range for screen scale. Z separates play and edit.
float lensEyeDelta() {
    return (float(CameraBlockPos.y) - 511.0) - CameraOffset.y - 0.3125;
}
// The server uses discrete X offsets so the GPU pointer, hover and server hit all use the same gain.
float lensPointerGain() { return 10.0 + round((-CameraOffset.x - 0.1875) * 128.0); }
bool lensStage() {
    float gain = lensPointerGain();
    if (gain < 7.0 || gain > 16.0 || abs(CameraOffset.x + 0.1875 + (gain - 10.0) / 128.0) >= 0.001) return false;
    float dy = lensEyeDelta();
    bool play = abs(CameraOffset.z + 0.6875) < 0.001 && dy >= -1.625 && dy <= 0.005;
    bool edit = abs(CameraOffset.z + 0.71875) < 0.001 && dy >= -0.005 && dy <= 1.625;
    return play || edit;
}
bool lensEditing() { return lensStage() && CameraOffset.z < -0.7; }
vec3 lensVertex(vec3 p) {
    // Undo the temporary camera translation before deriving quad extents or hover UVs.
    return vec3(-p.x, p.y + lensEyeDelta(), -p.z - (lensEditing() ? 0.03125 : 0.0));
}
vec2 lensAngles(mat4 view) {
    return degrees(vec2(atan(-view[2].x,-view[0].x), atan(view[1].z,view[1].y)));
}
// Same 16:9 contain projection for all world passes. Preserve the engine's depth convention.
vec4 lensProject(vec3 view, mat4 projection) {
    vec4 clip = projection * vec4(view,1.0);
    float aspect = ScreenSize.x / ScreenSize.y;
    clip.xy = view.xy * vec2(1.0/aspect,1.0) * 1.64 * min(1.0, aspect * 0.5625);
    return clip;
}
