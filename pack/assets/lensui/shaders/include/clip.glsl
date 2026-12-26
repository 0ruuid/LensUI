#moj_import <lensui:stage.glsl>

const float LENS_CLIP_XY_TILE = 32.0;
const float LENS_CLIP_Y_ORIGIN = 4096.0;
const float LENS_CLIP_Z_TILE = 8.0;
const float LENS_STAGE_UNIT = 0.0035;
const int LENS_CLIP_EDGE_MASK = 511;
const vec4 LENS_NO_CLIP = vec4(-1e10, -1e10, 1e10, 1e10);

// Same camera marker for the pointer, hit feedback and clipping. Never infer
// mouse gain from a single vertex: tiny quad offsets get amplified at the edges.
float lensStageScale() {
    float marker = 0.1875 + (lensPointerGain() - 10.0) / 128.0;
    return clamp(0.9 + (-CameraOffset.x - marker) * 1000.0, 0.5, 1.3);
}

// StageClip stamps the translation of cropped displays. Restore their position
// before projecting so the original model and panel edges keep their geometry.
vec4 lensUnclip(inout vec3 view, mat4 projection) {
    if (view.y < LENS_CLIP_Y_ORIGIN - LENS_CLIP_XY_TILE * 0.5 || view.z > -LENS_CLIP_Z_TILE) return LENS_NO_CLIP;
    ivec3 tile = ivec3(floor(vec3((view.x + LENS_CLIP_XY_TILE * 0.5) / LENS_CLIP_XY_TILE,
        (view.y - LENS_CLIP_Y_ORIGIN + LENS_CLIP_XY_TILE * 0.5) / LENS_CLIP_XY_TILE, -view.z / LENS_CLIP_Z_TILE)));
    view -= vec3(float(tile.x) * LENS_CLIP_XY_TILE, LENS_CLIP_Y_ORIGIN + float(tile.y) * LENS_CLIP_XY_TILE, -float(tile.z) * LENS_CLIP_Z_TILE);

    int lower = tile.x | (tile.y << 12);
    int upper = tile.z - 1;
    // Order in framebuffer coordinates, from lower left to upper right.
    ivec4 edges = ivec4(((lower >> 18) | (upper << 6)) & LENS_CLIP_EDGE_MASK, lower & LENS_CLIP_EDGE_MASK,
        (upper >> 3) & LENS_CLIP_EDGE_MASK, (lower >> 9) & LENS_CLIP_EDGE_MASK);
    float unit = LENS_STAGE_UNIT * lensStageScale();
    vec4 projected = lensProject(vec3(unit, -unit, -1.0), projection);
    vec2 step = projected.xy / projected.w * ScreenSize * 0.5;
    vec2 middle = ScreenSize * 0.5;
    vec4 limits = middle.xyxy + (vec4(edges) - vec4(241.0, 136.0, 241.0, 136.0)) * step.xyxy;
    return mix(limits, LENS_NO_CLIP, equal(edges, ivec4(0)));
}

vec3 lensClippedView(inout vec3 position, mat4 projection, out vec4 clip) {
    vec3 stamped = lensVertex(position);
    vec3 view = stamped;
    clip = lensUnclip(view, projection);
    position += (view - stamped) * vec3(-1.0, 1.0, -1.0);
    return view;
}
