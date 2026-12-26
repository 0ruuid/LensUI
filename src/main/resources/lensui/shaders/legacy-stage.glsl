#moj_import <minecraft:globals.glsl>
// LegacyClock sends a negative game tick to this connection only. Vanilla clocks are nonnegative.
// Discard the fractional frame and the elapsed ticks within this 14-tick slot.
float lensSlot() { return floor((-GameTime * 24000.0 - 1000.0) / 14.0); }
bool lensStage() { return lensSlot() >= 0.0 && lensSlot() < 1620.0; }
bool lensEditing() { return lensStage() && lensSlot() >= 810.0; }
float lensPointerGain() { return 7.0 + floor(mod(lensSlot(),810.0) / 81.0); }
float lensStageScale() { return (50.0 + mod(lensSlot(),81.0)) * 0.01; }
vec3 lensVertex(vec3 p) { return vec3(-p.x, p.y, -p.z); }
