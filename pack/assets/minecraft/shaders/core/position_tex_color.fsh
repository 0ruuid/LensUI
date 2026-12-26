#version 330
#moj_import <minecraft:dynamictransforms.glsl>
uniform sampler2D Sampler0;
in vec2 texCoord0;
in vec4 vertexColor;
in vec2 lensCorner;
in vec2 lensPoint;
flat in float lensHalfHeight;
out vec4 fragColor;

// Recover the entire axis-aligned sprite in GUI units. Gradients also work
// when batching rotates or mirrors the four vertex indices.
bool lensHudSprite() {
    vec2 dx = dFdx(lensCorner), dy = dFdy(lensCorner);
    vec2 span = 1.0 / max(vec2(length(dx),length(dy)),vec2(1e-6));
    vec2 scale = vec2(dFdx(lensPoint.x),dFdy(lensPoint.y));
    vec2 size = round(abs(scale)*span);
    vec2 offset = lensCorner - 0.5;
    vec2 center = lensPoint - vec2(dot(offset,dx),dot(offset,dy))*span*span*scale;
    float x = abs(center.x);
    float bottom = lensHalfHeight + center.y;
    // 26.2 crosshair and its attack indicator. A menu icon at the same
    // height must not be suppressed just because it crosses the center.
    if (size==vec2(15,15) && x<1.1 && abs(center.y)<1.1) return true;
    if (size==vec2(16,16) && x<1.1 && abs(center.y+17.0)<1.1) return true;
    if (size.y==4.0 && size.x<=16.0 && abs(center.x-size.x*0.5+8.0)<1.1 && abs(center.y+11.0)<1.1) return true;
    if (x>125.0 || bottom>64.0) return false;
    if (size==vec2(182,22) && abs(bottom-11.0)<1.1) return true;
    if (size==vec2(24,23) && abs(bottom-11.5)<1.1) return true;
    if (size==vec2(29,24) && x>91.0 && bottom<14.0) return true;
    if (size.x<=18.0 && size.y<=18.0 && x>91.0 && bottom<22.0) return true;
    // Hearts, food, armor, air and the contextual experience bar.
    if (size.x==9.0 && size.y<=10.0 && bottom>25.0 && x<96.0) return true;
    return size.x<=182.0 && size.y==5.0 && abs(bottom-26.5)<1.1;
}

void main() {
    vec4 color = texture(Sampler0,texCoord0) * vertexColor;
    if (lensHalfHeight<0.0 || (lensHalfHeight>0.0 && lensHudSprite())) discard;
    if (color.a==0.0) discard;
    fragColor = color * ColorModulator;
}
