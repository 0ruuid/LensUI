#version 330
#moj_import <minecraft:dynamictransforms.glsl>
#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
#moj_import <minecraft:fog.glsl>
in float sphericalVertexDistance;
in float cylindricalVertexDistance;
#endif
uniform sampler2D Sampler0;
in vec4 vertexColor;
in vec2 texCoord0;
in vec2 lensCorner;
flat in vec4 lensCrop;
out vec4 fragColor;
void main() {
    vec4 sampleColor=texture(Sampler0,texCoord0);
#ifdef IS_GRAYSCALE
    sampleColor=sampleColor.rrrr;
#endif
    vec4 result=sampleColor*vertexColor;
#ifndef IS_SEE_THROUGH
    result*=ColorModulator;
#endif
#ifdef IS_GUI
    if (lensCrop.x<0.0) {
        ivec3 rgb=ivec3(round(255.0*vertexColor.rgb));
        bool xp=abs(lensCorner.x)<=40.0 && lensCorner.y>=22.0 && lensCorner.y<=37.0 &&
            (all(equal(rgb,ivec3(128,255,32))) || all(equal(rgb,ivec3(0))));
        if (lensCrop.x < -1.5 || xp || (abs(lensCorner.x)<105.0 && lensCorner.y<22.0)) discard;
    } else
#endif
    if(any(notEqual(lensCrop,vec4(0,0,1,1)))) {
        // The crop fractions are screen-oriented even if the quad's base index changes.
        vec2 d=lensCorner-.5;
        vec2 dx=dFdx(lensCorner), dy=dFdy(lensCorner);
        vec2 local=.5+vec2(dot(d,dx),-dot(d,dy))/max(vec2(length(dx),length(dy)),vec2(1e-6));
        if(any(lessThan(local,lensCrop.xy)) || any(greaterThan(local,lensCrop.zw))) discard;
    }
    if(result.a<0.1) discard;
#ifdef IS_SEE_THROUGH
    fragColor=result*ColorModulator;
#elif defined(IS_GUI)
    fragColor=result;
#else
    fragColor=apply_fog(result,sphericalVertexDistance,cylindricalVertexDistance,FogEnvironmentalStart,FogEnvironmentalEnd,FogRenderDistanceStart,FogRenderDistanceEnd,FogColor);
#endif
}
