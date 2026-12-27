#version 330
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:globals.glsl>
#moj_import <lensui:clip_test.glsl>
#ifndef IS_SEE_THROUGH
#moj_import <minecraft:fog.glsl>
in float sphericalVertexDistance;
in float cylindricalVertexDistance;
#endif
in vec4 vertexColor;
in vec2 lensUV;
flat in int lensStyle;
flat in vec2 lensPointer;
flat in float lensGlyphPx;
out vec4 fragColor;
// Signed distance in logical pixels. The tip stays on the CPU hit point at every GUI scale.
float capsule(vec2 p,vec2 a,vec2 b,float r) {
    vec2 d=b-a;
    return length(p-a-d*clamp(dot(p-a,d)/dot(d,d),0.,1.))-r;
}
float pointerShape(vec2 p) {
    if(lensStyle==5) {
        vec2 q=abs(p-vec2(8,9));
        return min(capsule(q,vec2(0),vec2(0,5),.38),capsule(q,vec2(0,5),vec2(2.15,5.45),.43));
    }
    if(lensStyle==6) {
        float d=capsule(p,vec2(6.5,3.2),vec2(6.5,10),1.15);
        d=min(d,capsule(p,vec2(8.8,6.7),vec2(8.8,10.3),1.12));
        d=min(d,capsule(p,vec2(11,7.55),vec2(11,10.4),1.05));
        d=min(d,capsule(p,vec2(12.9,8.7),vec2(12.6,11.1),.92));
        d=min(d,capsule(p,vec2(3.15,9.0),vec2(7.2,13.5),1.12));
        return min(d,length(max(abs(p-vec2(9.4,11.25))-vec2(1.68,1.1),0.))-2.27);
    }
    const vec2 v[7]=vec2[7](vec2(2.5,2.6),vec2(11.7,10.25),vec2(7.70,10.25),
        vec2(10.14,14.66),vec2(8.02,15.7),vec2(5.62,11.08),vec2(2.5,14.10));
    float d=99.; bool inside=false;
    for(int i=0,j=6;i<7;j=i++) {
        vec2 a=v[i],b=v[j];
        d=min(d,capsule(p,a,b,0.));
        if((a.y>p.y)!=(b.y>p.y) && p.x<(b.x-a.x)*(p.y-a.y)/(b.y-a.y)+a.x) inside=!inside;
    }
    return (inside ? -d : d)-.14;
}
void main() {
    // Derivatives must be evaluated before any conditional discard. A different
    // quad base index can rotate or mirror lensUV, but never the physical edges.
    vec2 dx = dFdx(lensUV), dy = dFdy(lensUV);
    if (lensClipped()) discard;
    vec2 uv = gl_FragCoord.xy / ScreenSize;
    if(lensStyle==1 || lensStyle==5 || lensStyle==6) {
        vec2 p=lensUV*vec2(16,18);
        float aa=clamp(fwidth(p.x)*.70,.10,.65);
        float d=pointerShape(p);
        float shadow=.34*(1.-smoothstep(.38,1.90,pointerShape(p-vec2(.30,.68))));
        float a=1.-smoothstep(.73-aa,.73+aa,d);
        vec3 paper=vec3(1.0);
        vec3 ink=vec3(.035);
        vec3 rgb=mix(paper,ink,smoothstep(-aa,aa,d));
        if(max(a,shadow)<.01) discard;
        fragColor=vec4(rgb,max(a,shadow));
        return;
    }
    if(lensStyle==3) {
        // Coarse charcoal masonry behind the 16:9 stage, not a colored halo.
        vec2 grid=floor(uv*ScreenSize/max(3.0,ScreenSize.y/72.0));
        float grain=fract(sin(dot(grid,vec2(17.13,79.3)))*134.13);
        fragColor=vec4(vec3(.094,.094,.106)+floor(grain*3.)*.00001,1.);
        return;
    }
    vec4 c = vertexColor * ColorModulator;
    if(c.a<0.1) discard;
    if(lensStyle==4 || lensStyle==7 || lensStyle==9 || lensStyle==10 || lensStyle==11 || lensStyle==12 || lensStyle==13) {
        vec2 stepPx = max(vec2(length(dx),length(dy)),vec2(1e-6));
        vec2 span = 1.0/stepPx;
        vec2 d = lensUV - 0.5;
        vec2 centered = vec2(dot(d,dx),dot(d,dy))*span*span;
        vec2 lo = gl_FragCoord.xy - centered - 0.5*span;
        vec2 hi = lo + span;
        if(lensStyle==12) {
            // Crop the 4 px spaces and the 10 px spacer rows to vanilla's 3 px inset.
            vec4 edge = vec4(gl_FragCoord.xy-lo,hi-gl_FragCoord.xy) - lensGlyphPx * vec4(2.,8.,1.,8.);
            float rim = min(min(edge.x,edge.z),min(edge.y,edge.w));
            if(rim<0.) discard;
            float height = (gl_FragCoord.y - lo.y) / span.y;
            vec3 border = mix(vec3(33,6,51), vec3(46,10,84), height) / 255.0;
            fragColor = rim<lensGlyphPx ? vec4(border,min(1.0,c.a*255.0/240.0)) : c;
            return;
        }
        bool hover = (lensStyle==4 || lensStyle==7 || lensStyle==13) && lensPointer.x>=0.0 &&
            all(greaterThanEqual(lensPointer,lo)) && all(lessThan(lensPointer,hi));
        float unit=max(1.,floor(min(ScreenSize.x/480.,ScreenSize.y/270.)*.82+.5));
        // Pixel distances: left, bottom, right, top. Never assume U runs along X.
        vec4 edge = floor(vec4(gl_FragCoord.xy-lo,hi-gl_FragCoord.xy)+.001)/unit;
        float side = min(edge.x,edge.z);
        float rim = min(side,min(edge.y,edge.w));
        bool pressed = lensStyle==9;
        bool disabled = lensStyle==10;
        bool well = lensStyle==7;
        bool frame = lensStyle==11;
        vec3 face = hover && lensStyle==4 ? mix(c.rgb,vec3(1.),.14) : c.rgb;
        vec3 line = vec3(.068,.068,.078);
        if(min(span.x,span.y)>unit*4.) {
            if(rim<1.) c.rgb=hover ? vec3(1.) : line;
            else if(well) {
                c.rgb = edge.w<2.5 ? face*.64 : (edge.y<2. ? mix(face,vec3(1.),.17) : face);
            } else if(pressed) {
                c.rgb = edge.w<3. ? line : (edge.w<4. ? face*.69 : face*.92);
            } else if(disabled) {
                c.rgb = edge.y<3. ? face*.80 : face;
            } else if(frame) {
                if(edge.w<2.) c.rgb=mix(face,vec3(1.),.27);
                else if(edge.y<3.) c.rgb=face*.60;
                else if(side<2.) c.rgb=mix(face,vec3(1.),.10);
                else c.rgb=face;
            } else {
                // Continuous lower lip, with a narrow highlight inside the face.
                float lip = min(4., floor(span.y/unit*.25));
                if(edge.y<lip) c.rgb=face*.68;
                else if(edge.w<2.) c.rgb=mix(face,vec3(1.),.70);
                else if(side<2.) c.rgb=mix(face,vec3(1.),.32);
                else c.rgb=face;
            }
        }
    }
#ifndef IS_SEE_THROUGH
    c = apply_fog(c,sphericalVertexDistance,cylindricalVertexDistance,FogEnvironmentalStart,FogEnvironmentalEnd,FogRenderDistanceStart,FogRenderDistanceEnd,FogColor);
#endif
    fragColor = c;
}
